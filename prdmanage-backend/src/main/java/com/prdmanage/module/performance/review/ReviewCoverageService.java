package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.prdmanage.common.CurrentUser;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** The independently supplied manifest is read only from the operator's configured directory. */
@Service
public class ReviewCoverageService {
    private final ReviewAccessPolicy access;
    private final ReviewCoverageReconciler coverage;
    private final ReviewWriteGuard guard;
    private final String directory;
    private final ObjectMapper json;

    public ReviewCoverageService(ReviewAccessPolicy access, ReviewCoverageReconciler coverage,
            ReviewWriteGuard guard, ObjectMapper json, @Value("${prdmanage.review.manifest-directory:}") String directory) {
        this.access = access;
        this.coverage = coverage;
        this.guard = guard;
        this.directory = directory;
        this.json = json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public record Command(String requestId, String workflowType, LocalDate cutoffDate, String runId) {}

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public JsonNode check(CurrentUser actor, Command request) {
        access.admin(actor);
        access.require(actor,"CALCULATE");
        String type = request.workflowType();
        if (type==null || !ReviewOaEvidence.types().contains(type) || request.cutoffDate()==null
                || request.runId()==null || !request.runId().matches("[1-9][0-9]{0,17}"))
            throw ReviewErrors.invalid("核对流程、日期或批次无效");
        long batch = Long.parseLong(request.runId());
        String filename = type+"-"+request.cutoffDate()+"-"+batch+".json";
        return guard.once(actor,"RECONCILE",filename,request.requestId(),request,()->{
            var expected = manifest(filename);
            var result = coverage.reconcile(actor,type,batch,request.cutoffDate(),expected==null ? null : filename,expected);
            // Resync is always an explicit action through the original OA authorization and audit route.
            String endpoint = type.equals("BSCM04") ? "/api/oa-sync/runs" : "/api/oa-sync/presales/runs?workflowType="+type;
            return Map.of("state",result.state(),"missingCount",result.missing().size(),"extraCount",result.extra().size(),
                    "changedCount",result.changed().size(),"syncEndpoint",endpoint,
                    "syncHint",type.equals("BSCM04") ? "指定覆盖在途单的 startDate，完成后按新批次复核" : "选择 FULL，完成后按新批次复核");
        });
    }

    private Map<String,String> manifest(String filename) {
        if (directory.isBlank()) return null;
        Path path = Path.of(directory).resolve(filename);
        if (!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) return null;
        try {
            if (Files.size(path)>16*1024*1024) throw ReviewErrors.invalid("对照清单超出读取范围");
            var root = json.readTree(path.toFile());
            if (root==null || !root.isObject() || !root.path("complete").isBoolean()
                    || !root.path("complete").booleanValue() || !root.path("orders").isObject()) return null;
            var entries = new TreeMap<String,String>();
            root.path("orders").fields().forEachRemaining(entry->{
                var value = entry.getValue().asText();
                if (entry.getKey().isBlank() || entry.getKey().length()>160
                        || !Set.of("WORKING","DONE").contains(value))
                    throw ReviewErrors.invalid("对照单号或节点分类无效");
                entries.put(entry.getKey(),value);
            });
            return entries;
        } catch (IOException e) {
            throw ReviewErrors.invalid("无法读取独立对照清单");
        }
    }
}

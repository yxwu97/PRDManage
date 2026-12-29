package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.OaExpectedDate;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import com.prdmanage.module.performance.review.ReviewOaBackfillMapper.Batch;
import com.prdmanage.module.performance.review.ReviewOaBackfillMapper.Observation;
import com.prdmanage.module.performance.review.ReviewOaBackfillMapper.Row;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Reconstruct missing links only. Never modify previously observed facts or award coverage. */
@Service
public class ReviewOaBackfillService {
    private final ReviewAccessPolicy access;
    private final ReviewWriteGuard guard;
    private final ReviewOaBackfillMapper batches;
    private final ReviewOaFactMapper facts;
    private final ReviewCoverageReconciler coverage;
    private final BusinessClock clock;
    private final ObjectMapper json;

    public ReviewOaBackfillService(ReviewAccessPolicy access, ReviewWriteGuard guard, ReviewOaBackfillMapper batches,
                                   ReviewOaFactMapper facts, ReviewCoverageReconciler coverage,
                                   BusinessClock clock, ObjectMapper json) {
        this.access = access;
        this.guard = guard;
        this.batches = batches;
        this.facts = facts;
        this.coverage = coverage;
        this.clock = clock;
        this.json = json;
    }

    public record Request(String requestId, String workflowType, String runId) {}

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public JsonNode restore(CurrentUser actor, Request input) {
        access.admin(actor);
        access.require(actor,"CALCULATE");
        String type = input.workflowType();
        if (type==null || !ReviewOaEvidence.types().contains(type)
                || input.runId()==null || !input.runId().matches("[1-9][0-9]{0,18}"))
            throw ReviewErrors.invalid("补采流程或批次号无效");
        long run;
        try { run = Long.parseLong(input.runId()); }
        catch (NumberFormatException invalid) { throw ReviewErrors.invalid("批次号无效"); }
        return guard.once(actor,"OA_BACKFILL",type+"/"+run,input.requestId(),input,()->restoreBatch(type,run));
    }

    private Object restoreBatch(String type, long run) {
        Batch batch = batches.lockLatest(type).orElseThrow(()->resync(type));
        if (batch.id()!=run || !"SUCCEEDED".equals(batch.status()) || batch.failed()!=0
                || batch.total()==null || batch.total()<0 || batch.finished()==null
                || batch.finished().isBefore(batch.started()) || batch.finished().isAfter(clock.utcDateTime()))
            throw resync(type);
        var observed = batches.observations(type,run);
        int missing = batch.total()-observed.size();
        if (missing<0) throw resync(type);
        if (missing>0) {
            // Adding keys would invalidate an external attestation. Require a new upstream run instead.
            if (batches.certified(type,run)) throw resync(type);
            restoreMissing(type,batch,observed);
            observed = batches.observations(type,run);
            if (observed.size()!=batch.total()) throw resync(type);
        }
        coverage.finished(type,run);
        long changed = observed.stream().filter(o->!o.quality().equals(
                ReviewOaEvidence.effectiveQuality(type,o.node(),o.quality()))).count();
        return Map.of("workflowType",type,"runId",Long.toString(run),"observed",observed.size(),
                "inserted",missing,"reclassified",changed,"resyncRequired",changed>0,
                "cutoffDate",clock.businessDate().toString(),"syncHint",hint(type));
    }

    private void restoreMissing(String type, Batch batch, List<Observation> observed) {
        var existing = new HashMap<String,Long>();
        for (var o : observed) existing.put(o.key(),o.source());
        var rows = batches.snapshot(type,batch);
        if (rows.size()!=batch.total()) throw resync(type);
        long count = 0;
        for (var row : rows) {
            ArrayNode raw = sourceRows(type,row);
            count += raw.size();
            Long prior = existing.remove(row.key());
            if (prior!=null) {
                if (prior!=row.source()) throw resync(type);
                continue;
            }
            JsonNode mapping=read(type,row.mapping());
            facts.observeSnapshot(type,row.key(),row.source(),batch.id(),raw,owners(type,mapping),
                    expected(type,raw,mapping));
        }
        if (!existing.isEmpty() || batch.rawCount()!=null && count!=batch.rawCount()) throw resync(type);
    }

    private ArrayNode sourceRows(String type, Row row) {
        if (!(read(type,row.raw()) instanceof ArrayNode raw) || raw.isEmpty()) throw resync(type);
        for (var line : raw) {
            if (!line.isObject() || !row.key().equals(line.path("DANH").asText("").strip())) throw resync(type);
        }
        if ("MISSING_NODE".equals(ReviewOaEvidence.parse(type,raw).quality())) throw resync(type);
        return raw;
    }

    // Only new, paired state/date metadata can vouch for a value carried from an earlier import.
    // Older snapshots did not retain YUJWCRQ, so even an apparent missing key is ambiguous.
    private OaExpectedDate expected(String type,ArrayNode raw,JsonNode mapping) {
        if (!ReviewOaEvidence.expectedWorkflow(type)) return null;
        String state=mapping.path("expectedState").textValue();
        JsonNode value=mapping.get("expectedDate");
        LocalDate date=null;
        if (value!=null && !value.isNull()) {
            if (!value.isTextual()) throw resync(type);
            try { date=LocalDate.parse(value.textValue()); }
            catch (DateTimeParseException invalid) { throw resync(type); }
            if (date.getYear()<1000 || date.getYear()>9999) throw resync(type);
        }
        var resolved=OaExpectedDate.resolve(raw,date);
        if (!resolved.state().equals(state) || !Objects.equals(date,resolved.date())) throw resync(type);
        return resolved;
    }

    private List<Long> owners(String type, JsonNode snapshot) {
        // An earlier owner cannot safely be inferred from a live, editable participant relation.
        // Once a manual assignment is protected, ownerIds can still refer to the last OA-applied list.
        if (snapshot.path("ownersConfirmed").asBoolean(false)) throw resync(type);
        var ids = snapshot.path("ownerIds");
        if (!ids.isArray()) throw resync(type);
        var result = new TreeSet<Long>();
        for (var value : ids) {
            if (!(value.isIntegralNumber() || value.isTextual()) || !value.asText().matches("[1-9][0-9]{0,18}"))
                throw resync(type);
            try { result.add(Long.parseLong(value.asText())); }
            catch (NumberFormatException invalid) { throw resync(type); }
        }
        return List.copyOf(result);
    }

    private JsonNode read(String type, String text) {
        if (text==null || text.isBlank()) throw resync(type);
        try { return json.readTree(text); }
        catch (JsonProcessingException invalid) { throw resync(type); }
    }

    private static ApiException resync(String type) {
        return ReviewErrors.conflict("无法可靠还原原始批次，请重新同步并核对。"+hint(type));
    }

    private static String hint(String type) {
        return "BSCM04".equals(type) ? "运维工单同步指定覆盖在途单的开始日期" : "技术支持同步选择对应流程并全量同步";
    }
}

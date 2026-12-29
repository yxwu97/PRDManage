package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.*;
import com.prdmanage.module.performance.review.ReviewTaskSelection.Task;
import java.time.LocalDate;
import java.util.*;

import org.springframework.stereotype.Service;

@Service
public class ReviewInputService {
    private final ReviewRdTaskMapper rd;
    private final ReviewOaFactMapper oa;
    private final ReviewCoverageReconciler coverage;
    private final ReviewPublicationMapper db;
    private final ObjectMapper json;

    public ReviewInputService(ReviewRdTaskMapper rd,ReviewOaFactMapper oa,ReviewCoverageReconciler coverage,
            ReviewPublicationMapper db,ObjectMapper json) {
        this.rd=rd; this.oa=oa; this.coverage=coverage; this.db=db; this.json=json;
    }

    public record Snapshot(List<Task> tasks,JsonNode marks,boolean complete) {
        boolean ready(boolean support) {
            return (!support || complete) && tasks.stream().noneMatch(t->support!="RD_TASK".equals(t.sourceType())
                && "PENDING".equals(t.state()) && t.owners().isEmpty());
        }
    }

    public Snapshot load(LocalDate cutoff) {
        return read(cutoff,null);
    }

    Snapshot load(LocalDate cutoff,ReviewRuleSet rules) {
        return rules.expectedDates() ? read(cutoff,rules) : load(cutoff);
    }

    private Snapshot read(LocalDate cutoff,ReviewRuleSet extended) {
        var status=coverage.status(cutoff);
        var marks=json.createObjectNode();
        marks.put("cutoff",cutoff.toString());
        marks.set("coverage",json.valueToTree(status));
        marks.set("batches",json.valueToTree(db.batches(cutoff)));
        // Legacy watermarks remain byte-for-byte comparable.
        if (extended!=null) marks.put("ruleVersion",extended.version);
        boolean revised = extended != null && extended.revised();
        var tasks=new ArrayList<>(revised ? oa.load(cutoff,true,true)
                : extended==null ? oa.load(cutoff) : oa.load(cutoff,true));
        tasks.addAll(revised ? rd.load(cutoff,true) : rd.load(cutoff));
        tasks.sort(Comparator.comparing(Task::sourceType).thenComparing(Task::sourceKey));
        try {
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            for (Task task:tasks) {
                var node=(com.fasterxml.jackson.databind.node.ObjectNode)json.valueToTree(task);
                node.set("owners",json.valueToTree(new TreeSet<>(task.owners())));
                digest.update(json.writeValueAsBytes(node));
            }
            marks.put("inputDigest",HexFormat.of().formatHex(digest.digest()));
        } catch (Exception e) { throw new IllegalStateException("无法核对月表输入",e); }
        return new Snapshot(tasks,marks,status.size()==5 && status.values().stream().allMatch("COMPLETE"::equals));
    }

    public void verify(LocalDate cutoff,String stored) {
        db.lockSources();
        if (!same(stored,load(cutoff))) throw new Changed();
    }

    void verify(LocalDate cutoff,String stored,ReviewRuleSet rules) {
        if (!rules.expectedDates()) {
            verify(cutoff,stored);
            return;
        }
        db.lockSources();
        if (!same(stored,load(cutoff,rules))) throw new Changed();
    }

    static final class Changed extends com.prdmanage.common.ApiException {
        Changed() {
            super(org.springframework.http.HttpStatus.CONFLICT,"REVIEW_CONFLICT","来源或截止日期已变化，请刷新后重新核对");
        }
    }

    public void requireSame(String stored,Snapshot current) {
        if (stored==null) throw ReviewErrors.recalculate("缺少核算依据");
        if (!same(stored,current)) throw ReviewErrors.recalculate("来源已变化");
    }

    boolean same(String stored,Snapshot current) {
        if (stored==null) return false;
        try {
            return json.readTree(stored).equals(json.readTree(current.marks().toString()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw ReviewErrors.conflict("缺少来源水位");
        }
    }
}

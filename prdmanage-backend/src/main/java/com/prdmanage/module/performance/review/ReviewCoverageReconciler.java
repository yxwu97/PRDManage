package com.prdmanage.module.performance.review;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewCoverageReconciler {
    private final ReviewCoverageMapper mapper;
    private final BusinessClock clock;
    private final ReviewAccessPolicy policy;

    public ReviewCoverageReconciler(ReviewCoverageMapper mapper, BusinessClock clock, ReviewAccessPolicy policy) {
        this.mapper = mapper;
        this.clock = clock;
        this.policy = policy;
    }

    public static String compare(Map<String,String> expected, Map<String,String> observed, boolean successful) {
        if (!successful) return "INCOMPLETE";
        if (expected==null) return "UNKNOWN";
        return expected.equals(observed) && expected.values().stream().allMatch(s -> Set.of("WORKING","DONE").contains(s))
                ? "COMPLETE" : "INCOMPLETE";
    }

    public Map<String,String> status(LocalDate cutoff) {
        var result = new TreeMap<String,String>();
        ReviewOaEvidence.types().forEach(type->result.put(type,"UNKNOWN"));
        var covered = new HashMap<String,Long>();
        for (var row:mapper.history(cutoff)) {
            result.put(row.type(),row.state());
            covered.put(row.type(),row.run());
        }
        // A run can finish before its coverage transaction commits. Do not reuse yesterday's
        // or a preceding run's attestation in this window, including after a process crash.
        mapper.latestRuns(cutoff).forEach((type,run)->{
            long previous = covered.getOrDefault(type,0L);
            if (run.id() >= previous && !run.successful()) result.put(type,"INCOMPLETE");
            else if (run.id() > previous) result.put(type,"UNKNOWN");
        });
        return Map.copyOf(result);
    }

    // Date-filtered synchronization alone does not prove that every in-flight order was included.
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void finished(String type,long run) {
        mapper.lockSource();
        boolean succeeded = mapper.success(type,run);
        mapper.observe(type,run,clock.businessDate(),succeeded ? "UNKNOWN" : "INCOMPLETE",clock.utcDateTime());
        // Only a successful batch may register new evidence against a frozen sheet.
        if (succeeded) mapper.recordDifferences(type,run,clock.utcDateTime());
    }

    public record Comparison(String state, Set<String> missing, Set<String> extra, Set<String> changed) {}

    // A trusted full source manifest is supplied separately; never use the import itself as its own baseline.
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Comparison reconcile(CurrentUser actor,String type,long run,LocalDate cutoff,
                                String baselineRef,Map<String,String> expected) {
        mapper.lockSource();
        policy.admin(actor);
        policy.require(actor,"CALCULATE");
        if (!ReviewOaEvidence.types().contains(type) || cutoff.isAfter(clock.businessDate()))
            throw ReviewErrors.invalid("核对流程或日期无效");
        var latest = mapper.lockLatest(type,cutoff).orElseThrow(ReviewErrors::missing);
        var actualRun = mapper.latestRuns(cutoff).get(type);
        if (latest!=run || actualRun!=null && actualRun.id()>run) throw ReviewErrors.conflict("请核对最新批次");
        var actual = mapper.observed(type,cutoff);
        if (baselineRef==null || baselineRef.isBlank()) expected = null;
        String state = compare(expected,actual,actualRun!=null && actualRun.id()==run && actualRun.successful());
        var missing = new TreeSet<String>();
        var extra = new TreeSet<String>();
        var changed = new TreeSet<String>();
        if (expected!=null) {
            missing.addAll(expected.keySet());
            missing.removeAll(actual.keySet());
            extra.addAll(actual.keySet());
            extra.removeAll(expected.keySet());
            for (var entry : expected.entrySet()) {
                var value = actual.get(entry.getKey());
                if (value!=null && !value.equals(entry.getValue())) changed.add(entry.getKey());
            }
        }
        var comparison = new Comparison(state,missing,extra,changed);
        String detail = comparison.toString();
        if (detail.length()>14000) detail = "missing="+missing.size()+",extra="+extra.size()+",changed="+changed.size();
        mapper.attest(type,run,cutoff,state,baselineRef,detail,clock.utcDateTime());
        return comparison;
    }
}

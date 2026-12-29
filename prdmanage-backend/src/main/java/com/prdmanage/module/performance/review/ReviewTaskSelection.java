package com.prdmanage.module.performance.review;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public final class ReviewTaskSelection {
    private ReviewTaskSelection() {}

    public record Task(String sourceType, String sourceKey, Long factId, String sourceVersion, String label,
                       LocalDate plannedOn, LocalDate completedOn, String state, String reason,
                       Set<Long> owners, int overdueDays, String businessNo) {
        public Task { owners = Set.copyOf(owners); }

        public String indicator() {
            return "RD_TASK".equals(sourceType) ? "RD" : "SUPPORT";
        }

        Task numbered(String number) {
            return new Task(sourceType,sourceKey,factId,sourceVersion,label,plannedOn,completedOn,state,reason,owners,overdueDays,number);
        }
    }

    /** A shared source stays immutable. Only this employee's sheet sees the decision. */
    public record ScopedTask(Task task, BigDecimal effectiveDeduction, Long changeId) {
        static ScopedTask of(Task task, ReviewAdjustmentDecision decision) {
            if (!"INCLUDED".equals(task.state())) return new ScopedTask(task,null,null);
            var original = ReviewAdjustmentDecision.original(task.overdueDays());
            return decision == null ? new ScopedTask(task,original,null)
                    : new ScopedTask(task,decision.effective(original),decision.changeId());
        }
    }

    public static List<ScopedTask> adjusted(List<Task> tasks, Set<Long> users, long user,
                                            Map<ReviewAdjustmentDecision.Key,ReviewAdjustmentDecision> decisions) {
        return adjusted(tasks,users,user,decisions,false);
    }

    static List<ScopedTask> adjusted(List<Task> tasks,Set<Long> users,long user,
                                    Map<ReviewAdjustmentDecision.Key,ReviewAdjustmentDecision> decisions,boolean expectedDates) {
        return scope(tasks,users).stream().map(task -> {
            if (expectedDates && ReviewOaEvidence.expectedWorkflow(task.sourceType()) && task.overdueDays()==0)
                return ScopedTask.of(task,null);
            var key = new ReviewAdjustmentDecision.Key(user,task.indicator(),task.sourceType(),task.sourceKey());
            return ScopedTask.of(task,decisions.get(key));
        }).toList();
    }

    public static Task classify(String type, String key, Long factId, String version, String label, LocalDate plan,
                                LocalDate done, String quality, Set<Long> owners, LocalDate cutoff) {
        return classify(type,key,factId,version,label,plan,done,quality,owners,cutoff,false,false);
    }

    static Task classify(String type,String key,Long factId,String version,String label,LocalDate plan,
                         LocalDate done,String quality,Set<Long> owners,LocalDate cutoff,boolean byExpected,boolean invalid) {
        return classify(type,key,factId,version,label,plan,done,quality,owners,cutoff,byExpected,invalid,false);
    }

    static Task classify(String type,String key,Long factId,String version,String label,LocalDate plan,
                         LocalDate done,String quality,Set<Long> owners,LocalDate cutoff,boolean byExpected,
                         boolean invalid,boolean includeMissingPlan) {
        boolean finished = "DONE".equals(quality);
        boolean missing = finished && done == null;
        if (!finished || done != null && done.isAfter(cutoff)) done = null;
        String state = "EXCLUDED", reason;
        if ("UNASSIGNED".equals(quality)) reason = "节点未分配";
        else if ("CONFLICT".equals(quality) || "MISSING_NODE".equals(quality)) {
            state = "PENDING";
            reason = "CONFLICT".equals(quality) ? "来源字段冲突" : "缺少节点证据";
        } else if (plan == null && !byExpected && !includeMissingPlan) reason = "缺计划日";
        else if (missing) {
            state = "PENDING";
            reason = "缺完成日期";
        } else if (done != null && done.isBefore(cutoff.withDayOfMonth(1))) reason = "月初前已完成";
        else if (owners.isEmpty()) {
            state = "PENDING";
            reason = "负责人未核实";
        } else if (byExpected && invalid && plan==null) {
            state="PENDING";
            reason="预计完成日期异常且无可信日期，来源字段冲突";
        } else {
            state = "INCLUDED";
            reason = plan==null ? "OA 未提供预计完成日期，不判延期" : done == null ? "截止未完成" : "当月完成";
            if (plan==null && includeMissingPlan)
                reason = byExpected ? "缺预计完成日期，不判延期，不计无逾期奖励数量" : "缺计划日，不判延期，不计无逾期奖励数量";
            if (byExpected && invalid) reason+="，预计完成日期异常，沿用最近可信 OA 日期";
        }
        int days = "INCLUDED".equals(state) && plan!=null ? ReviewOverdueRules.days(plan,done,cutoff) : 0;
        return new Task(type,key,factId,version,label,plan,done,state,reason,owners,days,
            "RD_TASK".equals(type)?null:key);
    }

    public static List<Task> scope(List<Task> tasks, Set<Long> users) {
        record Key(String type, String key) {}
        var unique = new LinkedHashMap<Key, Task>();
        for (var task : tasks) {
            if (Collections.disjoint(users, task.owners())) continue;
            unique.putIfAbsent(new Key(task.sourceType(), task.sourceKey()), task);
        }
        return List.copyOf(unique.values());
    }
}

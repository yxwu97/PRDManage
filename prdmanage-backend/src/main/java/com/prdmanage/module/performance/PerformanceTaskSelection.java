package com.prdmanage.module.performance;

import com.prdmanage.module.performance.review.LegacyPeriodPolicy;

import static com.prdmanage.module.performance.PerformanceEvaluationRules.assessmentPeople;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectScopePolicy;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.performance.PerformanceEvaluationRules.AssessmentPeriod;
import com.prdmanage.module.performance.PerformanceEvaluationRules.TaskMetric;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionService;
import java.time.LocalDate;
import java.time.YearMonth;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class PerformanceTaskSelection {
    private final PermissionService permissions;
    private final PerformanceMapper people;
    private final ObjectScopePolicy access;
    private final LegacyPeriodPolicy policy;

    PerformanceTaskSelection(PermissionService permissions, PerformanceMapper people, ObjectScopePolicy access, LegacyPeriodPolicy policy) {
        this.permissions = permissions;
        this.people = people;
        this.access = access;
        this.policy=policy;
    }

    public SqlScope scope(CurrentUser actor, long ownerId, Assessment assessment, LocalDate businessDate) {
        if (!permissions.hasAction(actor, "PERFORMANCE", "VIEW") || !permissions.hasAction(actor, "RD_TASK", "VIEW")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无操作权限");
        }
        if (policy.active()) throw new ApiException(HttpStatus.CONFLICT,"HISTORICAL_TASKS","请通过历史考核查看归档任务");
        people.person(assessmentPeople(permissions, actor, null, true, true, ownerId))
                .orElseThrow(SystemChecks::notFound);
        var period = AssessmentPeriod.forMonth(assessment.month(), businessDate);
        return PerformanceTaskMapper.selection(ownerId, period, access.scope(actor, TargetType.RD_TASK, "t"),
                assessment.metric());
    }

    public record Assessment(YearMonth month, TaskMetric metric) {
        public static Assessment parse(String month, String metric) {
            return new Assessment(AssessmentPeriod.parseTaskMonth(month), TaskMetric.parse(metric));
        }
    }
}

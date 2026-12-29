package com.prdmanage.module.performance.review;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.performance.PerformanceEvaluationRules;
import com.prdmanage.module.system.permission.PermissionService;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ReviewAccessPolicy {
    private final PermissionService permissions;
    private final ReviewAccessMapper mapper;
    private final Set<String> grants;
    private final ReviewPeriodMapper periods;
    private final boolean rehearsal;
    private final ReviewAssignmentMapper assignments;
    private final ReviewTypes dates;
    private final ReviewRefreshMapper refresh;

    public boolean enabled(CurrentUser actor, ReviewPeriodMapper.Cutover cut) {
        return rehearsal || cut.active() || (actor.systemAdmin() && cut.activationMonth()!=null);
    }
    private void requireEnabled(CurrentUser actor) {
        if (!rehearsal && !enabled(actor,periods.cutover())) throw ReviewErrors.denied();
    }

    public ReviewAccessPolicy(PermissionService permissions, ReviewAccessMapper mapper, ReviewPeriodMapper periods,
            ReviewAssignmentMapper assignments, ReviewTypes dates, ReviewRefreshMapper refresh,
            @Value("${PRD_PERFORMANCE_IT:false}") boolean rehearsal,
            @Value("${prdmanage.review.grants:}") String grants) {
        this.periods = periods;
        this.assignments = assignments;
        this.dates = dates;
        this.refresh = refresh;
        this.rehearsal = rehearsal && Set.of("prdmanage_performance_it","prdmanage_review_demo")
            .contains(mapper.databaseName());
        this.permissions = permissions;
        this.mapper = mapper;
        this.grants = new HashSet<>(Arrays.asList(grants.split(",")));
    }

    public void admin(CurrentUser actor) {
        requireEnabled(actor);
        if (!actor.systemAdmin()) throw ReviewErrors.denied();
    }
    public void view(CurrentUser actor) {
        requireEnabled(actor);
        if (!permissions.hasAction(actor,"PERFORMANCE","VIEW")) throw ReviewErrors.denied();
    }
    public boolean all(CurrentUser actor) {
        return "ALL".equals(permissions.effectiveScope(actor,"PERFORMANCE"));
    }

    String memberRole(CurrentUser actor) {
        String role=assignments.roleAt(actor.id(),dates.current());
        return "SUPPORT_LEAD".equals(role) ? "SUPPORT_MEMBER" : "RD_LEAD".equals(role) ? "RD_MEMBER" : null;
    }

    public boolean monthlyAdjustmentEntry(CurrentUser actor) {
        return adjustmentPeriod(dates.current()) && (actor.systemAdmin() || memberRole(actor)!=null);
    }

    boolean rolePending(java.time.LocalDate month) {
        return refresh.rolePending(month);
    }

    boolean checkAssignment(java.time.LocalDate month,boolean pending) {
        return pending || month.equals(dates.current());
    }

    boolean emptyRoster(java.time.LocalDate month) { return mapper.emptyRoster(month); }

    boolean canViewAdjustments(CurrentUser actor) {
        return originalAdjustmentView(actor) || monthlyAdjustmentEntry(actor);
    }

    boolean originalAdjustmentView(CurrentUser actor) {
        return permissions.hasAction(actor,PerformanceEvaluationRules.ADJUSTMENT_MODULE,"VIEW")
                && permissions.hasAction(actor,"PERFORMANCE","VIEW");
    }

    boolean adjustmentPeriod(java.time.LocalDate month) {
        var cut = periods.cutover();
        return cut.active() && cut.activationMonth()!=null && !month.isBefore(cut.activationMonth());
    }

    void adjustmentView(CurrentUser actor,java.time.LocalDate month) {
        if (!canViewAdjustments(actor)) throw ReviewErrors.denied();
        if (!adjustmentPeriod(month)) throw ReviewErrors.conflict("该月份未启用月度绩效调整");
    }
    public void person(CurrentUser actor, long id) {
        view(actor);
        var scope = PerformanceEvaluationRules.peopleScope(permissions, actor, "PERFORMANCE","u");
        if (!mapper.includes(id,scope)) throw ReviewErrors.missing();
    }
    public List<String> actions(CurrentUser actor) {
        view(actor);
        return com.prdmanage.module.system.permission.PermissionCatalog.REVIEW_WRITES
            .stream().filter(a -> grants.contains(actor.id()+":"+a))
            .filter(a -> !Set.of("CALCULATE","FREEZE","EVENT").contains(a) || all(actor)).toList();
    }
    public void require(CurrentUser actor, String action) {
        if (!actions(actor).contains(action)) throw ReviewErrors.denied();
    }
}

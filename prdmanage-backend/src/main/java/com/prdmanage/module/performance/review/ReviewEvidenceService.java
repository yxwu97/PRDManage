package com.prdmanage.module.performance.review;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectScopePolicy;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewEvidenceService {
    private final ReviewEvidenceMapper mapper;
    private final ReviewAccessPolicy access;
    private final ReviewPeriodMapper periods;
    private final ObjectScopePolicy objects;
    private final PermissionService permissions;
    private final ReviewAdjustmentAccess adjustments;
    private final ReviewRefreshStatusService refresh;

    public ReviewEvidenceService(ReviewEvidenceMapper mapper, ReviewAccessPolicy access, ReviewPeriodMapper periods,
                                 ObjectScopePolicy objects, PermissionService permissions, ReviewAdjustmentAccess adjustments,
                                 ReviewRefreshStatusService refresh) {
        this.refresh=refresh;
        this.mapper = mapper;
        this.access = access;
        this.periods = periods;
        this.objects = objects;
        this.permissions = permissions;
        this.adjustments = adjustments;
    }

    public boolean full(CurrentUser actor, String indicator) {
        if (actor == null || indicator == null) return false;
        return switch (indicator) {
            case "SUPPORT" -> unrestricted(actor, TargetType.ISSUE) && unrestricted(actor, TargetType.PRESALES_SUPPORT);
            case "RD" -> unrestricted(actor, TargetType.RD_TASK);
            case "STANDARD", "TRAINING", "MANAGEMENT", "CUSTOMER", "PROPOSAL" -> true;
            default -> false;
        };
    }

    private boolean unrestricted(CurrentUser actor, TargetType type) {
        return actor.systemAdmin() || (permissions.hasAction(actor, type.name(), "VIEW")
                && "ALL".equals(permissions.effectiveScope(actor, type.name())));
    }

    public record Evidence(String visibility, BigDecimal base, BigDecimal bonus, BigDecimal deduction,
                           BigDecimal score, boolean confirmedZero, PageResult<?> page,
                           String serverMonth,String revision,String periodVersion,LocalDate cutoffDate,ReviewRefreshTypes.Live live,
                           boolean roleRefreshPending, Average average) {}
    public record Participant(String userId,String displayName,BigDecimal personalScore) {}
    public record Average(int count,BigDecimal personalScore,List<Participant> participants) {}
    public record Event(String eventKey, String kind, int quantity, BigDecimal recognizedPoints,
                        String provider, String evidenceRef, String description, String changeId) {}
    public record Task(String sourceType, String sourceKey, String businessNo, String label, String nodeName, LocalDate plannedOn,
                       LocalDate completedOn, String completionField, int overdueDays, LocalDate overdueStart,
                       LocalDate overdueEnd, BigDecimal deduction, String state, String reason,
                       BigDecimal originalDeduction, BigDecimal fixedDeduction, BigDecimal effectiveDeduction,
                       String limitReason, String description, String changeId) {}

    @Transactional(readOnly = true)
    public Object evidence(CurrentUser actor, LocalDate month, long user, String indicator,
                           String revision, int pageNum, int pageSize) {
        return evidence(actor,month,user,indicator,revision,null,pageNum,pageSize);
    }

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Object evidence(CurrentUser actor, LocalDate month, long user, String indicator,
                           String revision, String periodVersion, int pageNum, int pageSize) {
        access.person(actor, user);
        var period = periods.find(month).orElseThrow(ReviewErrors::missing);
        if (!Long.toString(period.revision()).equals(revision)
                || periodVersion!=null && !Long.toString(period.version()).equals(periodVersion)) {
            throw ReviewErrors.conflict("月表版本已变化，请刷新后重新核对");
        }
        var line = mapper.line(period,user,indicator).orElseThrow(ReviewErrors::missing);
        var paging = SystemChecks.page(pageNum, pageSize);
        boolean complete = full(actor, indicator);
        boolean auto = "SUPPORT".equals(indicator) || "RD".equals(indicator);
        boolean details = adjustments.canRead(actor,month,user);
        var page = auto ? mapper.tasks(scopes(actor,indicator,complete), period, line.sheetId(), indicator, paging, details)
                : mapper.events(line.sheetId(), indicator, paging, details);
        boolean zero = !auto && mapper.confirmedZero(line.sheetId(),indicator);
        var live=refresh.live(month,period);
        if (!complete) return new Evidence("LIMITED", null, null, null, null, false, page,
                refresh.serverMonth(),revision,Long.toString(period.version()),period.cutoffDate(),live,refresh.rolePending(month),null);
        Average average=null;
        if (auto && ReviewRuleSet.V3.version.equals(period.ruleVersion()) && access.all(actor)) {
            var members=mapper.averageParticipants(line.sheetId(),indicator);
            if (!members.isEmpty()) average=new Average(members.size(),members.getFirst().personalScore(),members);
        }
        return new Evidence("FULL", line.base(), line.bonus(), line.deduction(), line.score(), zero, page,
                refresh.serverMonth(),revision,Long.toString(period.version()),period.cutoffDate(),live,refresh.rolePending(month),average);
    }

    private Map<TargetType,ObjectScopePolicy.SqlScope> scopes(CurrentUser actor,String indicator,boolean complete) {
        if (complete) return Map.of();
        var sources = "RD".equals(indicator) ? Map.of(TargetType.RD_TASK, "rd")
                : Map.of(TargetType.ISSUE, "iss", TargetType.PRESALES_SUPPORT, "ps");
        Map<TargetType,ObjectScopePolicy.SqlScope> scopes = new HashMap<>();
        sources.forEach((type,alias)->scopes.put(type,permissions.hasAction(actor,type.name(),"VIEW")
                ? objects.scope(actor,type,alias) : new ObjectScopePolicy.SqlScope("1=0", Map.of())));
        return scopes;
    }
}

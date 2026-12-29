package com.prdmanage.module.performance.review;

import static com.prdmanage.module.performance.review.ReviewAdjustmentTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectScopePolicy;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.performance.PerformanceEvaluationRules;
import com.prdmanage.module.system.permission.PermissionService;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ReviewAdjustmentAccess {
    private final ReviewAccessPolicy access;
    private final ReviewAccessMapper mapper;
    private final ReviewAssignmentMapper assignments;
    private final ReviewTypes dates;
    private final ObjectScopePolicy objects;
    private final PermissionService permissions;

    public ReviewAdjustmentAccess(ReviewAccessPolicy access, ReviewAccessMapper mapper,
            ReviewAssignmentMapper assignments, ReviewTypes dates, ObjectScopePolicy objects, PermissionService permissions) {
        this.access=access;
        this.mapper=mapper;
        this.assignments=assignments;
        this.dates=dates;
        this.objects=objects;
        this.permissions=permissions;
    }

    private SqlScope people(CurrentUser actor) {
        if (actor.systemAdmin()) return new SqlScope("1=1",Map.of());
        return access.originalAdjustmentView(actor)
                ? PerformanceEvaluationRules.adjustmentPeopleScope(permissions,actor,"u")
                : new SqlScope("1=0",Map.of());
    }

    boolean canSeePeriodTotals(CurrentUser actor) {
        return access.originalAdjustmentView(actor) && access.all(actor) && "ALL".equals(permissions.effectiveScope(actor,"PERFORMANCE_ADJUSTMENT"));
    }

    boolean emptyRoster(CurrentUser actor,LocalDate month) {
        return canSeePeriodTotals(actor) && access.emptyRoster(month);
    }

    public boolean canRead(CurrentUser actor,LocalDate month,long userId) {
        return access.adjustmentPeriod(month) && mapper.includes(userId,people(actor));
    }

    private Writer writer(CurrentUser actor,LocalDate month) {
        boolean pending=access.rolePending(month);
        return new Writer(actor.id(),actor.systemAdmin(),actor.systemAdmin()?null:access.memberRole(actor),
                pending,access.checkAssignment(month,pending));
    }

    boolean responsible(Writer writer,LocalDate month,long userId,String role) {
        return writer.includes(userId,role) && (writer.admin() || !writer.checkAssignment()
                || role.equals(assignments.roleAt(userId,month)));
    }

    private SqlScope withDuty(SqlScope original,Writer writer,LocalDate month) {
        if (writer.admin() || writer.memberRole()==null) return original;
        var params=new java.util.HashMap<String,Object>(original.parameters());
        params.put("dutyActor",writer.actor());
        params.put("dutyMonth",month);
        params.put("dutyRole",writer.memberRole());
        // A duty can narrow immediately. It never expands access to an older group's data.
        String effective=writer.checkAssignment()?" AND ds.role_id="+ReviewAccessMapper.EFFECTIVE_ROLE:"";
        String duty="""
            u.id<>:dutyActor AND EXISTS (
                SELECT 1 FROM t_review_period dp
                JOIN t_review_sheet ds ON ds.month=dp.month AND ds.revision=dp.revision
                JOIN t_review_member dm ON dm.month=ds.month AND dm.user_id=ds.user_id AND dm.role_id=ds.role_id
                JOIN t_review_role dr ON dr.id=ds.role_id
                WHERE dp.month=:dutyMonth AND ds.user_id=u.id AND dm.in_roster=1 AND dr.code=:dutyRole%s)
            """.formatted(effective);
        return new SqlScope("(("+original.predicate()+") OR ("+duty+"))",params);
    }

    record SourceAccess(SqlScope predicate, boolean support, boolean rd, boolean canSupport, boolean canRd) {}

    // Original-document visibility is independent of adjustment and team-lead rights.
    SourceAccess originalAccess(CurrentUser actor) {
        var allowed=new EnumMap<TargetType,SqlScope>(TargetType.class);
        boolean rd=source(actor,TargetType.RD_TASK,"rd",allowed);
        boolean issue=source(actor,TargetType.ISSUE,"iss",allowed);
        boolean support=source(actor,TargetType.PRESALES_SUPPORT,"ps",allowed) && issue;
        boolean canSupport=support || allowed.containsKey(TargetType.ISSUE) || allowed.containsKey(TargetType.PRESALES_SUPPORT);
        return new SourceAccess(ReviewAccessMapper.sources(allowed,support,rd),support,rd,canSupport,
                rd || allowed.containsKey(TargetType.RD_TASK));
    }

    Scope scope(CurrentUser actor,LocalDate month) {
        access.adjustmentView(actor,month);
        var source=originalAccess(actor);
        var writer=writer(actor,month);
        var originalPeople=people(actor);
        var originalSources=source.predicate();
        boolean duty=writer.admin() || writer.memberRole()!=null;
        return new Scope(withDuty(originalPeople,writer,month),withDuty(originalSources,writer,month),
                originalPeople,originalSources,writer,source.support(),source.rd(),duty || source.canSupport(),
                duty || source.canRd());
    }

    private boolean source(CurrentUser actor,TargetType type,String alias,Map<TargetType,SqlScope> allowed) {
        if (actor.systemAdmin()) return true;
        if (!permissions.hasAction(actor,type.name(),"VIEW")) return false;
        allowed.put(type,objects.scope(actor,type,alias));
        return "ALL".equals(permissions.effectiveScope(actor,type.name()));
    }

    public void requireWrite(CurrentUser actor,LocalDate month,long revision,long userId,String key,boolean fromList) {
        access.adjustmentView(actor,month);
        if (!fromList) {
            access.person(actor,userId);
            if (!canRead(actor,month,userId)) throw ReviewErrors.denied();
        }
        var writer=writer(actor,month);
        var target=mapper.targetRole(month,revision,userId,withDuty(people(actor),writer,month));
        String role=target.code();
        if (!responsible(writer,month,userId,role)) throw ReviewErrors.denied();
        if (writer.rolePending()) throw ReviewErrors.conflict("人员角色变化尚未核对，请核算后刷新");
        if (!applicable(role,indicator(key,true),target.ruleVersion())) throw ReviewErrors.invalid("当前岗位不适用该指标");
    }

    public void requireSource(CurrentUser actor,LocalDate month,long revision,long userId,String key,long inputId) {
        var scope=scope(actor,month);
        if (!automatic(key) || !mapper.includes(userId,scope.people())
                || !mapper.source(month,revision,userId,key,inputId,scope.sources()))
            throw ReviewErrors.missing();
    }

    static boolean applicable(String role,String key,String ruleVersion) {
        return role!=null && ReviewTemplates.NAMES.containsKey(role)
                && !(ReviewRuleSet.V3.version.equals(ruleVersion) && recordOnly(role,key));
    }

    static boolean recordOnly(String role,String key) {
        return "MANAGEMENT".equals(key) && ("SUPPORT_MEMBER".equals(role) || "RD_MEMBER".equals(role));
    }

    static String disabledReason(Writer writer,ReviewPeriodMapper.Period p,long user,String role,boolean signed,String key) {
        if (role==null || role.isBlank()) return "尚未分配绩效角色";
        if (!applicable(role,key,p.ruleVersion())) return "当前岗位不适用该指标";
        if ("FROZEN".equals(p.state())) return "考核月已冻结";
        if (signed) return "已签字或批准";
        if (!writer.includes(user,role)) return "无权调整该员工";
        if (writer.rolePending()) return "人员角色变化尚未核对";
        return null;
    }

    static Map<String,List<String>> actions(String role,String reason,boolean canSupport,boolean canRd,String ruleVersion) {
        if (reason!=null) return Map.of();
        var actions=new LinkedHashMap<String,List<String>>();
        for (String key:INDICATORS) {
            if ("SUPPORT".equals(key) && !canSupport || "RD".equals(key) && !canRd) continue;
            if (applicable(role,key,ruleVersion))
                actions.put(key,automatic(key)?List.of("SET","RESTORE"):List.of("ADD","EDIT","REMOVE"));
        }
        return actions;
    }

    Map<String,List<String>> sheetActions(CurrentUser actor,ReviewPeriodMapper.Period p,long user,
                                         String role,boolean signed) {
        if (!access.adjustmentPeriod(p.month()) || !canRead(actor,p.month(),user)) return Map.of();
        var writer=writer(actor,p.month());
        if (!responsible(writer,p.month(),user,role)) return Map.of();
        String reason=disabledReason(writer,p,user,role,signed,null);
        if (reason!=null) return Map.of();
        var result=actions(role,null,permissions.hasAction(actor,"ISSUE","VIEW")
                || permissions.hasAction(actor,"PRESALES_SUPPORT","VIEW"),permissions.hasAction(actor,"RD_TASK","VIEW"),p.ruleVersion());
        if (recordOnly(role,"MANAGEMENT")) result.remove("MANAGEMENT");
        return result;
    }
}

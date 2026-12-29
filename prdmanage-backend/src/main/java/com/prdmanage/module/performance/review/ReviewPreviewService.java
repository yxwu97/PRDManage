package com.prdmanage.module.performance.review;

import com.prdmanage.common.*;
import com.prdmanage.module.performance.PerformanceEvaluationRules;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionService;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ReviewPreviewService {
    private final ReviewAccessPolicy access;
    private final ReviewTypes dates;
    private final ReviewPeriodMapper periods;
    private final ReviewMembershipMapper members;
    private final PermissionService permissions;
    private final ReviewPeriodService policy;
    public ReviewPreviewService(ReviewAccessPolicy access,ReviewTypes dates,ReviewPeriodMapper periods,
            ReviewMembershipMapper members,PermissionService permissions,ReviewPeriodService policy) {
        this.policy=policy;
        this.access=access; this.dates=dates; this.periods=periods; this.members=members;
        this.permissions=permissions;
    }

    public Map<String,Object> list(CurrentUser actor,LocalDate month,String role,String q,int page,int size) {
        access.view(actor);
        var cut=periods.cutover();
        var res=new LinkedHashMap<String,Object>();
        // With no published sheet only an independently authorised initial calculation is possible.
        res.put("permissions",cut.active() && !month.isBefore(cut.activationMonth()) && month.isBefore(dates.current())
                ? access.actions(actor).stream().filter("CALCULATE"::equals).toList():List.of());
        res.put("legacyLastMonth",cut.active()?YearMonth.from(cut.activationMonth().minusMonths(1)).toString():null);
        res.put("revision",null);
        res.put("ruleVersion",policy.scoringRules(month,cut.ruleVersion()).version);
        res.put("periodVersion","0");
        res.put("periodState","PREVIEW");
        res.put("cutoffDate",month.isAfter(dates.current())?null:dates.cutoff(month));
        if (month.isAfter(dates.current()) || (cut.active() && month.isBefore(cut.activationMonth()))) {
            res.put("page",new PageResult<>(List.of(),0,page,size));
            return res;
        }
        var scope=PerformanceEvaluationRules.peopleScope(permissions,actor,"PERFORMANCE","u");
        var data=members.preview(basis(cut,month),scope,role,q,null,SystemChecks.page(page,size));
        res.put("page",new PageResult<>(data.items().stream().map(this::row).toList(),data.total(),page,size));
        return res;
    }

    public Map<String,Object> sheet(CurrentUser actor,LocalDate month,long id) {
        var cut=periods.cutover();
        if (month.isAfter(dates.current()) || (cut.active() && month.isBefore(cut.activationMonth())))
            throw ReviewErrors.missing();
        access.person(actor,id);
        var scope=PerformanceEvaluationRules.peopleScope(permissions,actor,"PERFORMANCE","u");
        var member=members.preview(basis(cut,month),scope,null,null,id,SystemChecks.page(1,10)).items().stream()
            .findFirst().orElseThrow(ReviewErrors::missing);
        var item=row(member);
        var rules=policy.scoringRules(month,cut.ruleVersion());
        item.put("ruleVersion",rules.version);
        item.put("lines",rules.lines((String)item.get("roleCode")));
        item.put("revision",null);
        return item;
    }

    private LocalDate basis(ReviewPeriodMapper.Cutover cut,LocalDate month) {
        return !cut.active() && cut.activationMonth()!=null?cut.activationMonth():month;
    }

    private Map<String,Object> row(ReviewMembershipMapper.Candidate member) {
        var item=new LinkedHashMap<String,Object>();
        String code=member.roleCode();
        item.put("userId",member.userId());
        item.put("displayName",member.displayName());
        item.put("roleCode",code);
        item.put("version",member.version());
        item.put("scores",Map.of());
        item.put("state",code==null?"PENDING":"PREVIEW");
        item.put("total",null);
        item.put("reason",code!=null?"模板预览，未生成成绩":member.verified()?"请核对绩效角色":"月初人员归属待核");
        return item;
    }
}

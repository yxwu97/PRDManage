package com.prdmanage.module.performance.review;

import com.prdmanage.common.*;
import com.prdmanage.module.performance.PerformanceEvaluationRules;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionService;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
public class ReviewQueryService {
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final ReviewQueryMapper mapper;
    private final ReviewAccessPolicy access;
    private final ReviewAdjustmentAccess adjustments;
    private final ReviewEvidenceService evidence;
    private final ReviewPeriodMapper periods;
    private final ReviewPreviewService previews;
    private final PermissionService permissions;
    private final ReviewRefreshStatusService refresh;

    public ReviewQueryService(com.fasterxml.jackson.databind.ObjectMapper json,ReviewQueryMapper mapper,ReviewAccessPolicy access,ReviewEvidenceService evidence,
            ReviewPeriodMapper periods,ReviewPreviewService previews,PermissionService permissions,
            ReviewAdjustmentAccess adjustments,ReviewRefreshStatusService refresh) {
        this.refresh=refresh;
        this.adjustments=adjustments;
        this.json=json; this.mapper=mapper; this.access=access; this.evidence=evidence; this.periods=periods;
        this.previews=previews; this.permissions=permissions;
    }

    private Set<String> hidden(CurrentUser actor) {
        Set<String> result=new HashSet<>();
        for (String key:List.of("SUPPORT","RD")) if (!evidence.full(actor,key)) result.add(key);
        return result;
    }

    private static long prepare(Map<String,Object> row,Set<String> hidden) {
        row.put("userId",row.get("userId").toString());
        row.put("version",row.get("version").toString());
        var reasons=new ArrayList<String>();
        if (((Number)row.remove("rosterPending")).intValue()!=0) reasons.add("月初人员归属待核");
        if (row.get("roleCode")==null) reasons.add("未分配绩效角色");
        if (!reasons.isEmpty()) row.put("reason",String.join("，",reasons));
        row.put("restrictedIndicators",hidden);
        row.put("visibility",hidden.isEmpty()?"FULL":"LIMITED");
        if (!hidden.isEmpty()) row.put("total",null);
        return ((Number)row.remove("id")).longValue();
    }

    public Object list(CurrentUser actor,LocalDate month,String role,String q,int page,int size) {
        access.view(actor);
        var p=periods.find(month).orElse(null);
        if (p==null || p.revision()==0) {
            var live=refresh.live(month,p);
            if (live!=null) {
                var paging=SystemChecks.page(page,size);
                var result=new HashMap<String,Object>();
                result.put("page",new PageResult<>(List.of(),0,paging.number(),paging.size()));
                result.put("serverMonth",refresh.serverMonth());
                result.put("live",live);
                result.put("roleRefreshPending",refresh.rolePending(month));
                result.put("revision",null);
                result.put("periodVersion",null);
                result.put("periodState","CALCULATING");
                result.put("permissions",List.of());
                result.put("cutoffDate",live.cutoffDate());
                result.put("legacyLastMonth",YearMonth.from(periods.cutover().activationMonth()).minusMonths(1).toString());
                return result;
            }
            var result=previews.list(actor,month,role,q,page,size);
            result.put("serverMonth",refresh.serverMonth());
            result.put("live",null);
            result.put("roleRefreshPending",refresh.rolePending(month));
            return result;
        }
        var paging=SystemChecks.page(page,size);
        var scope=PerformanceEvaluationRules.peopleScope(permissions,actor,"PERFORMANCE","u");
        var result=mapper.page(p,scope,role,q,paging);
        var restricted=hidden(actor);
        Map<Long,Map<String,Object>> scores=new HashMap<>();
        for (var row:result.items()) {
            var values=new LinkedHashMap<String,Object>();
            scores.put(prepare(row,restricted),values);
            row.put("scores",values);
        }
        for (var score:mapper.scores(scores.keySet())) {
            scores.get(score.sheetId()).put(score.indicator(),restricted.contains(score.indicator())?null:score.score());
        }
        var response=new HashMap<String,Object>();
        response.put("page",result);
        response.put("ruleVersion",p.ruleVersion());
        if (!restricted.contains("SUPPORT")) {
            response.put("coverageReason",coverageReason(p));
            if (validSupport(p) && access.all(actor))
                response.put("oaWarnings",mapper.oaWarnings(p));
        }
        response.put("cutoffDate",p.cutoffDate());
        response.put("periodVersion",Long.toString(p.version()));
        response.put("revision",Long.toString(p.revision()));
        response.put("periodState",p.state());
        response.put("permissions",refresh.permitted(month,access.actions(actor)));
        response.put("serverMonth",refresh.serverMonth());
        response.put("live",refresh.live(month,p));
        response.put("roleRefreshPending",refresh.rolePending(month));
        response.put("emptyRoster",access.all(actor) && result.total()==0 && access.emptyRoster(month));
        response.put("accessStamp",refresh.accessStamp(actor,month,p.revision()));
        var cut=periods.cutover();
        response.put("legacyLastMonth",cut.active()?YearMonth.from(cut.activationMonth()).minusMonths(1).toString():null);
        return response;
    }

    private boolean validSupport(ReviewPeriodMapper.Period p) {
        // Unknown future rules can still display the stored snapshot, never trigger a recalculation here.
        return ReviewRuleSet.find(p.ruleVersion()).map(ReviewRuleSet::useValidSupport).orElse(false);
    }

    private String coverageReason(ReviewPeriodMapper.Period p) {
        var missing=new ArrayList<String>();
        try {
            var coverage=json.readTree(p.sourceWatermarks()).path("coverage");
            for(String flow:List.of("COM04","SER01","BSAL05","BSCM04","SER02")) {
                String state=coverage.path(flow).asText();
                if(!"COMPLETE".equals(state)) missing.add(flow+("INCOMPLETE".equals(state)?"（不完整）":"（未核实）"));
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return "来源核对记录不可用";
        }
        String prefix=validSupport(p)?"OA 来源提示：":"技术支持来源待核：";
        return missing.isEmpty()?null:prefix+String.join("、",missing);
    }

    public Map<String,Object> sheet(CurrentUser actor,LocalDate month,long user,String revision) {
        access.person(actor,user);
        var p=periods.find(month).orElse(null);
        if (p==null || p.revision()==0) {
            if (refresh.live(month,p)!=null) throw ReviewErrors.conflict("当月首次核算尚未完成，请稍后刷新");
            var preview=previews.sheet(actor,month,user);
            preview.put("live",null);
            preview.put("roleRefreshPending",refresh.rolePending(month));
            preview.put("serverMonth",refresh.serverMonth());
            return preview;
        }
        if (!Long.toString(p.revision()).equals(revision)) throw ReviewErrors.conflict("月表已更新，请刷新");
        var row=mapper.sheet(p,user).orElseThrow(ReviewErrors::missing);
        var restricted=hidden(actor);
        long sheet=prepare(row,restricted);
        row.put("revision",revision);
        row.put("periodVersion",Long.toString(p.version()));
        row.put("ruleVersion",p.ruleVersion());
        row.put("serverMonth",refresh.serverMonth());
        row.put("cutoffDate",p.cutoffDate());
        row.put("live",refresh.live(month,p));
        row.put("roleRefreshPending",refresh.rolePending(month));
        row.put("permissions",refresh.permitted(month,access.actions(actor)));
        row.put("adjustmentActions",adjustments.sheetActions(actor,p,user,(String)row.get("roleCode"),
                row.get("selfConfirmation")!=null || row.get("approval")!=null));
        var lines=mapper.lines(sheet);
        var scores=new LinkedHashMap<String,Object>();
        for (var line:lines) {
            var key=line.get("indicator").toString();
            if (restricted.contains(key)) {
                line.put("score",null); line.put("actual",null); line.put("reason","明细权限受限");
            } else if ("SUPPORT".equals(key) && validSupport(p)) {
                var warnings=new ArrayList<String>();
                String coverage=coverageReason(p);
                if (coverage!=null) warnings.add(coverage);
                var excluded=mapper.pendingReasons(sheet,key);
                if (!excluded.isEmpty()) warnings.add("未计分："+String.join("、",excluded));
                if (!warnings.isEmpty()) line.put("reason",String.join("；",warnings));
            } else if ("PENDING".equals(line.get("status"))) {
                if (Set.of("SUPPORT","RD").contains(key)) {
                    var reasons=new ArrayList<String>();
                    String coverage="SUPPORT".equals(key)?coverageReason(p):null;
                    if (coverage!=null) reasons.add(coverage);
                    reasons.addAll(mapper.pendingReasons(sheet,key));
                    line.put("actual",null);
                    line.put("reason",reasons.isEmpty()?"来源任务或负责人待核":String.join("；",reasons));
                } else line.put("reason","待认定");
            }
            scores.put(key,line.get("score"));
        }
        row.put("scores",scores);
        row.put("lines",lines);
        if (restricted.isEmpty()) {
            if (scores.get("SUPPORT")!=null && scores.get("RD")!=null) row.putAll(mapper.totals(sheet));
            String role=(String)row.get("roleCode");
            // Object visibility does not grant access to the entire performance roster.
            if (role!=null && !role.endsWith("_LEAD")) row.put("memberCount",1);
            else if (role!=null && access.all(actor))
                row.put("memberCount",1+mapper.countRole(month,role.replace("_LEAD","_MEMBER")));
        }
        return row;
    }
}

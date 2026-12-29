package com.prdmanage.module.performance.review;

import static com.prdmanage.module.performance.review.ReviewAdjustmentTypes.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.performance.review.ReviewPeriodMapper.Period;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class ReviewAdjustmentQueryService {
    private final ReviewTypes dates;
    private final ReviewRefreshStatusService refresh;
    private final ReviewPeriodMapper periods;
    private final ReviewAdjustmentAccess access;
    private final ReviewAdjustmentQueryMapper mapper;
    private final ReviewAdjustmentHistoryMapper history;
    private final ObjectMapper json;

    public ReviewAdjustmentQueryService(ReviewTypes dates,ReviewPeriodMapper periods,ReviewAdjustmentAccess access,
            ReviewAdjustmentQueryMapper mapper,ReviewAdjustmentHistoryMapper history,ObjectMapper json,ReviewRefreshStatusService refresh) {
        this.refresh=refresh;
        this.dates=dates;
        this.periods=periods;
        this.access=access;
        this.mapper=mapper;
        this.history=history;
        this.json=json;
    }

    private record Snapshot(Scope scope,Filter filter,Period period,Map<String,Object> person,String availability) {}

    private Snapshot snapshot(CurrentUser actor,LocalDate month,Query query,boolean target) {
        var scope=access.scope(actor,month);
        var filter=query.filter();
        if (target && (filter.userId()==null || filter.indicator()==null || filter.revision()==null))
            throw ReviewErrors.invalid("请提供员工、调整类型和月表版本");
        boolean future=month.isAfter(dates.current());
        var p=future?null:periods.find(month).orElse(null);
        if (p==null || p.revision()==0) {
            if (filter.userId()!=null && !access.canRead(actor,month,filter.userId())) throw ReviewErrors.missing();
            if (filter.revision()!=null) throw stale();
            return new Snapshot(scope,filter,null,null,future?"NOT_STARTED":"NOT_CALCULATED");
        }
        var person=filter.userId()==null?null:mapper.person(p,scope,filter.userId());
        if (filter.revision()!=null && filter.revision()!=p.revision()) throw stale();
        return new Snapshot(scope,filter,p,person,"READY");
    }

    private static com.prdmanage.common.ApiException stale() {
        return ReviewErrors.conflict("月表已更新，请刷新后核对");
    }

    public Listing list(CurrentUser actor,LocalDate month,Query query) {
        var snapshot=snapshot(actor,month,query,false);
        var p=snapshot.period();
        var filter=snapshot.filter();
        boolean pending=snapshot.scope().writer().rolePending();
        if (p==null) return Listing.empty(month,snapshot.availability(),filter.paging(),refresh.serverMonth(),refresh.live(month,null),pending);
        var page=mapper.list(p,snapshot.scope(),filter);
        for (var item:page.items()) prepare(snapshot,item,false);
        String empty=null;
        if (page.total()==0) {
            if (access.emptyRoster(actor,month)) empty="EMPTY_ROSTER";
            else if (snapshot.person()!=null && snapshot.person().get("roleCode")==null) empty="MISSING_ROLE";
            else if (automatic(filter.indicator()) && filter.q().isEmpty()) empty="NO_VISIBLE_DEDUCTIONS";
            else empty="NO_MATCH";
        }
        return new Listing(YearMonth.from(month).toString(),p.cutoffDate(),Long.toString(p.revision()),
                Long.toString(p.version()),p.ruleVersion(),p.state(),snapshot.availability(),empty,creates(snapshot),page,
                refresh.serverMonth(),refresh.live(month,p),refresh.accessStamp(actor,month,p.revision()),pending);
    }

    public Map<String,Object> editorContext(CurrentUser actor,LocalDate month,Query query) {
        var snapshot=snapshot(actor,month,query,true);
        var f=snapshot.filter();
        if (automatic(f.indicator())) throw ReviewErrors.invalid("自动项不支持人工事项录入");
        var p=snapshot.period();
        var row=snapshot.person();
        String role=(String)row.get("roleCode");
        if (!access.responsible(snapshot.scope().writer(),month,f.userId(),role)) throw ReviewErrors.denied();
        if (snapshot.scope().writer().rolePending()) throw ReviewErrors.conflict("人员角色变化尚未核对，请核算后刷新");
        String disabled=reason(snapshot,row,f.indicator());
        row.remove("originalPerson");
        row.put("indicator",f.indicator());
        row.put("revision",Long.toString(p.revision()));
        row.put("periodVersion",Long.toString(p.version()));
        row.put("actions",disabled==null?List.of("ADD","EDIT","REMOVE"):List.of());
        row.put("disabledReason",disabled);
        if (!ReviewAdjustmentAccess.applicable(role,f.indicator(),p.ruleVersion())) {
            row.put("confirmedZero",false);
            row.put("eventCount",0);
            return row;
        }
        var info=mapper.eventInfo(p,f.userId(),f.indicator());
        boolean registration=ReviewAdjustmentAccess.recordOnly(role,f.indicator());
        row.put("scoringMode",registration?"RECORD_ONLY":"SCORED");
        row.put("provider",registration?"研发中心、综合部":info.get("provider"));
        row.put("confirmedZero",((Number)info.get("zeroCount")).intValue()>0);
        row.put("eventCount",((Number)info.get("eventCount")).intValue());
        return row;
    }

    private List<String> creates(Snapshot snapshot) {
        var filter=snapshot.filter();
        if (automatic(filter.indicator())) return List.of();
        var roles=mapper.writableRoles(snapshot.period(),snapshot.scope(),filter.userId());
        return INDICATORS.stream().filter(k->!automatic(k))
                .filter(k->filter.indicator()==null || k.equals(filter.indicator()))
                .filter(k->roles.stream().anyMatch(role->ReviewAdjustmentAccess.applicable(role,k,snapshot.period().ruleVersion()))).toList();
    }

    public PageResult<Map<String,Object>> people(CurrentUser actor,LocalDate month,Query query) {
        var snapshot=snapshot(actor,month,query,false);
        var filter=snapshot.filter();
        if (snapshot.period()==null) return new PageResult<>(List.of(),0,1,filter.paging().size());
        var page=mapper.people(snapshot.period(),snapshot.scope(),filter);
        var scope=snapshot.scope();
        for (var row:page.items()) {
            var reason=reason(snapshot,row,filter.indicator());
            if (reason==null && ("SUPPORT".equals(filter.indicator()) && !scope.canSupport()
                    || "RD".equals(filter.indicator()) && !scope.canRd())) reason="无权查看相关业务单";
            row.put("disabledReason",reason);
            row.put("actions",ReviewAdjustmentAccess.actions((String)row.get("roleCode"),reason,
                    scope.canSupport(),scope.canRd(),snapshot.period().ruleVersion()));
        }
        return page;
    }

    private static String reason(Snapshot snapshot,Map<String,Object> row,String key) {
        boolean locked=((Number)row.remove("locked")).intValue()!=0;
        return ReviewAdjustmentAccess.disabledReason(snapshot.scope().writer(),snapshot.period(),
                Long.parseLong(row.get("userId").toString()),(String)row.get("roleCode"),locked,key);
    }

    private static Locator stable(Map<String,Object> row) {
        return new Locator(null,(String)row.get("sourceType"),(String)row.get("sourceKey"),
                (String)row.get("eventKey"),null,null);
    }

    public Map<String,Object> detail(CurrentUser actor,LocalDate month,Query query,Location location) {
        var snapshot=snapshot(actor,month,query,true);
        var filter=snapshot.filter();
        var locator=location.validate(filter.indicator(),false);
        if (locator.changeId()!=null) {
            var change=history.change(snapshot.period(),snapshot.scope(),filter,locator.changeId());
            if ("REMOVE".equals(change.get("operation"))) return deletion(snapshot,change);
            locator=stable(change);
        }
        var item=mapper.detail(snapshot.period(),snapshot.scope(),filter,locator);
        if (location.changeId()!=null && !location.changeId().equals(item.get("changeId"))) throw stale();
        prepare(snapshot,item,true);
        return item;
    }

    private Map<String,Object> deletion(Snapshot snapshot,Map<String,Object> change) {
        for (String field:List.of("displayName","userNo","originalPerson","version"))
            change.put(field,snapshot.person().get(field));
        change.put("month",YearMonth.from(snapshot.period().month()).toString());
        change.put("actions",List.of());
        change.put("status","MANUAL");
        change.put("deleted",true);
        impact(change,snapshot,true);
        return change;
    }

    public PageResult<Map<String,Object>> history(CurrentUser actor,LocalDate month,Query query,Location location,boolean focus) {
        var snapshot=snapshot(actor,month,query,true);
        var filter=snapshot.filter();
        var locator=location.validate(filter.indicator(),true);
        if (focus && locator.changeId()==null) throw ReviewErrors.invalid("定位保存回执需指定变更号");
        boolean stableKey=locator.sourceType()!=null || locator.eventKey()!=null;
        Long focusRevision=null;
        if (locator.changeId()!=null) {
            var change=history.change(snapshot.period(),snapshot.scope(),filter,locator.changeId());
            if (focus) focusRevision=Long.valueOf(change.get("toRevision").toString());
            var key=stable(change);
            locator=new Locator(null,key.sourceType(),key.sourceKey(),key.eventKey(),locator.changeId(),null);
        } else if (locator.inputId()!=null) {
            locator=stable(mapper.detail(snapshot.period(),snapshot.scope(),filter,locator));
        }
        var page=history.history(snapshot.period(),snapshot.scope(),filter,locator,focusRevision);
        // A visible, unchanged current record can have empty history. Hide absent and inaccessible keys alike.
        if (stableKey && page.total()==0) mapper.detail(snapshot.period(),snapshot.scope(),filter,locator);
        for (var row:page.items()) {
            // The same authorized sheet supplied the target, even if the current filter has no rows.
            row.put("displayName",snapshot.person().get("displayName"));
            row.put("userNo",snapshot.person().get("userNo"));
            boolean include=((Number)row.remove("batchImpact")).intValue()!=0;
            if (automatic(filter.indicator()))
                overdueRange(row,LocalDate.parse(row.get("cutoffDate").toString()));
            row.put("originalPerson",snapshot.person().get("originalPerson"));
            impact(row,snapshot,include);
        }
        return page;
    }

    private void prepare(Snapshot snapshot,Map<String,Object> row,boolean detail) {
        String key=(String)row.get("indicator");
        String blocked=reason(snapshot,row,key);
        var p=snapshot.period();
        row.put("month",YearMonth.from(p.month()).toString());
        row.put("disabledReason",blocked);
        List<String> actions;
        if (automatic(key)) {
            task(row,p);
            actions=row.get("fixedDeduction")==null?List.of("SET"):List.of("SET","RESTORE");
        } else {
            var event=new MonthlyReviewScorer.Event((String)row.get("kind"),((Number)row.get("quantity")).intValue(),
                    (BigDecimal)row.get("recognizedPoints"));
            boolean registration=ReviewAdjustmentAccess.recordOnly((String)row.get("roleCode"),key);
            row.put("signedPoints",registration?null:ReviewIndicatorRules.points(key,event));
            row.put("status","MANUAL");
            actions=List.of("EDIT","REMOVE");
        }
        row.put("actions",blocked==null?actions:List.of());
        boolean original=flag(row,"originalPerson");
        boolean source=flag(row,"originalSource");
        if (automatic(key) && (!original || !source)) {
            for (String field:List.of("title","nodeName","completionField","scopeReason")) row.remove(field);
        }
        var before=impact(row,snapshot,true);
        row.put("previousSignedPoints",before==null?null:before.get("signedPoints"));
        if (detail) {
            row.put("cutoffDate",p.cutoffDate());
            row.put("deleted",false);
            if (!original || !snapshot.scope().fullScore(key)) row.remove("score");
            if (!original || !snapshot.scope().fullTotal()) row.remove("total");
        } else {
            for (String field:List.of("score","total","beforeValue","afterValue","plannedOn","completedOn",
                    "overdueStart","overdueEnd","nodeName","completionField","scopeReason")) row.remove(field);
        }
    }

    private static void task(Map<String,Object> row,Period p) {
        int days=((Number)row.get("overdueDays")).intValue();
        var original=ReviewAdjustmentDecision.original(days);
        var fixed=(BigDecimal)row.get("fixedDeduction");
        var actual=Objects.requireNonNullElse((BigDecimal)row.get("effectiveDeduction"),original);
        row.put("originalDeduction",original);
        row.put("effectiveDeduction",actual);
        row.put("limitReason",ReviewAdjustmentDecision.limitReason(original,fixed));
        row.put("status",fixed==null?"ORIGINAL":"ADJUSTED");
        overdueRange(row,p.cutoffDate());
    }

    private static void overdueRange(Map<String,Object> row,LocalDate cutoff) {
        int days=((Number)row.get("overdueDays")).intValue();
        if (days<=0) return;
        LocalDate completed=row.get("completedOn")==null?null:LocalDate.parse(row.get("completedOn").toString());
        LocalDate end=completed==null || completed.isAfter(cutoff) ? cutoff : completed;
        row.put("overdueEnd",end);
        row.put("overdueStart",end.minusDays(days-1L));
    }

    private static boolean flag(Map<String,Object> row,String field) {
        return row.get(field) instanceof Number n && n.intValue()!=0;
    }

    private static BigDecimal delta(JsonNode before,JsonNode after,String field) {
        if (before==null || after==null || !before.path(field).isNumber() || !after.path(field).isNumber()) return null;
        return after.path(field).decimalValue().subtract(before.path(field).decimalValue());
    }

    private JsonNode impact(Map<String,Object> row,Snapshot snapshot,boolean include) {
        var scope=snapshot.scope();
        var key=(String)row.get("indicator");
        String currentRole=(String)row.get("roleCode");
        String changedRole=(String)row.remove("changedRoleCode");
        String role=changedRole==null ? currentRole : changedRole;
        boolean original=flag(row,"originalPerson");
        row.remove("originalPerson");
        row.remove("originalSource");
        var before=value((String)row.get("beforeValue"));
        var after=value((String)row.get("afterValue"));
        if (row.remove("priorAuditAllowed") instanceof Number allowed && allowed.intValue()==0 && before!=null)
            before.remove("description");
        String fallback=ReviewAdjustmentAccess.recordOnly(role,key)?"RECORD_ONLY":"SCORED";
        String mode=after==null?fallback:after.path("scoringMode").asText(fallback);
        if (before!=null) mode=before.path("scoringMode").asText(mode);
        boolean registration="MANAGEMENT".equals(key) && "RECORD_ONLY".equals(mode);
        if ("MANAGEMENT".equals(key)) row.put("scoringMode",ReviewAdjustmentAccess.recordOnly(currentRole,key)?"RECORD_ONLY":"SCORED");
        // The snapshot defines the numbers. Only the current responsibility can reveal their difference.
        String targetRole=snapshot.person()==null?currentRole:(String)snapshot.person().get("roleCode");
        long user=Long.parseLong(row.get("userId").toString());
        if (include && before!=null && after!=null && scope.writer().includes(user,targetRole)
                && (!scope.writer().rolePending() || access.responsible(scope.writer(),snapshot.period().month(),user,targetRole))) {
            row.put("scoreDelta",registration?BigDecimal.ZERO:delta(before,after,"score"));
            row.put("totalDelta",registration?BigDecimal.ZERO:delta(before,after,"total"));
        }
        for (var value:new ObjectNode[]{before,after}) {
            if (value==null) continue;
            if ("MANAGEMENT".equals(key)) {
                // Older snapshot JSON has no scoringMode. Classify against that revision's role.
                if (!value.hasNonNull("scoringMode")) value.put("scoringMode",mode);
                if ("RECORD_ONLY".equals(value.path("scoringMode").asText())) value.putNull("signedPoints");
            }
            if (!original) {
                value.remove(List.of("bonus","deduction","score","baselineScore","total","baselineTotal"));
            } else {
                if (!include || !scope.fullScore(key))
                    for (String field:List.of("bonus","deduction","score","baselineScore")) value.putNull(field);
                if (!include || !scope.fullTotal()) {
                    value.putNull("total");
                    value.putNull("baselineTotal");
                }
            }
            if (value.path("inputId").isNumber()) value.put("inputId",value.get("inputId").asText());
        }
        row.put("beforeValue",before);
        row.put("afterValue",after);
        return before;
    }

    private ObjectNode value(String raw) {
        if (raw==null) return null;
        try {
            return json.readTree(raw) instanceof ObjectNode value ? value : null;
        } catch (JsonProcessingException ex) {
            throw ReviewErrors.conflict("调整依据不可用，请核对变更记录");
        }
    }
}

package com.prdmanage.module.performance.review;

import static com.prdmanage.module.performance.review.ReviewAdjustmentEvent.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.stereotype.Service;

/** Computes a complete diff on the one candidate sheet created by the publication transaction. */
@Service
public class ReviewEventService {
    private static final Set<String> SHEET_FIELDS=Set.of("revision","version","indicator","events","confirmedZero","requestId");
    private static final Set<String> AUDIT_FIELDS=Set.of("auditVersion","removalReasons","confirmReplaceZero");
    private static final String LEGACY_DESCRIPTION="旧版月表未提供说明";
    private final ReviewEventMapper mapper;

    public ReviewEventService(ReviewEventMapper mapper) { this.mapper=mapper; }

    public record Change(String operation,String eventKey,String description,JsonNode before,JsonNode after) {}
    private record Plan(Map<String,ReviewAdjustmentEvent> rows,Map<String,String> removals,boolean legacy) {}

    public List<Change> apply(long sheet,String role,JsonNode input,boolean fromList) {
        return apply(sheet,role,input,fromList,ReviewRuleSet.V1);
    }

    List<Change> apply(long sheet,String role,JsonNode input,boolean fromList,ReviewRuleSet rules) {
        String indicator=input.path("indicator").asText();
        boolean registration=fromList && !rules.revised() && ReviewAdjustmentAccess.recordOnly(role,indicator);
        if (!registration && (Set.of("SUPPORT","RD").contains(indicator)
                || ReviewTemplates.lines(role).stream().noneMatch(l->l.indicator().equals(indicator))))
            throw ReviewErrors.invalid("该指标不能录入事项");
        var current=new LinkedHashMap<String,ReviewAdjustmentEvent>();
        for (var row:mapper.events(sheet,indicator)) current.put(row.eventKey(),row);
        var plan=fromList?single(indicator,input,current):group(indicator,input,current);
        validate(sheet,current,plan,input,registration,rules);
        var changes=write(sheet,current,plan,registration);
        if (fromList && changes.isEmpty()) throw ReviewErrors.invalid("未修改任何事项");
        return changes;
    }

    private Plan single(String indicator,JsonNode input,Map<String,ReviewAdjustmentEvent> current) {
        var rows=new LinkedHashMap<>(current);
        String operation=input.path("operation").asText();
        String description=required(input,"description",500);
        String key;
        if ("ADD".equals(operation)) {
            if (input.has("eventKey")) throw ReviewErrors.invalid("新事项编号由系统生成");
            key=UUID.randomUUID().toString();
            rows.remove("ZERO:"+indicator);
        } else {
            if (!"EDIT".equals(operation) && !"REMOVE".equals(operation)) throw ReviewErrors.invalid("无效的事项操作");
            key=key(input);
            if (!current.containsKey(key)) throw ReviewErrors.missing();
            if ("REMOVE".equals(operation)) {
                rows.remove(key);
                return new Plan(rows,Map.of(key,description),false);
            }
        }
        rows.put(key,parse(indicator,key,input.path("event"),current.get(key),false,description));
        return new Plan(rows,Map.of(),false);
    }

    private static boolean legacy(JsonNode input) {
        var version=input.path("auditVersion");
        boolean legacy=version.isMissingNode();
        if (!legacy && (!version.isIntegralNumber() || !version.canConvertToInt() || version.intValue()!=2))
            throw ReviewErrors.invalid("不支持的月表审计版本");
        input.fieldNames().forEachRemaining(field -> {
            if (!SHEET_FIELDS.contains(field) && (legacy || !AUDIT_FIELDS.contains(field)))
                throw ReviewErrors.invalid("月表请求包含未声明的扩展字段");
        });
        return legacy;
    }

    private Plan group(String indicator,JsonNode input,Map<String,ReviewAdjustmentEvent> current) {
        boolean legacy=legacy(input);
        var events=input.path("events");
        var confirmed=input.path("confirmedZero");
        if (!events.isArray() || events.size()>500 || !confirmed.isBoolean() || confirmed.booleanValue()!=events.isEmpty())
            throw ReviewErrors.invalid("请填写事项或明确零次");
        var rows=new LinkedHashMap<String,ReviewAdjustmentEvent>();
        if (confirmed.booleanValue()) {
            var marker=zero(indicator);
            rows.put(marker.eventKey(),current.getOrDefault(marker.eventKey(),marker));
        }
        for (var data:events) {
            String key=key(data);
            var row=parse(indicator,key,data,current.get(key),legacy,null);
            if (rows.putIfAbsent(key,row)!=null) throw ReviewErrors.invalid("事项编号重复");
        }
        return new Plan(rows,removals(input.path("removalReasons")),legacy);
    }

    private Map<String,String> removals(JsonNode reasons) {
        if (reasons.isMissingNode()) return Map.of();
        if (!reasons.isArray() || reasons.size()>500) throw ReviewErrors.invalid("删除原因格式错误");
        var result=new HashMap<String,String>();
        for (var item:reasons) {
            if (!item.isObject() || item.size()!=2 || result.putIfAbsent(key(item),required(item,"reason",500))!=null)
                throw ReviewErrors.invalid("请按事项编号逐项填写删除原因");
        }
        return result;
    }

    private void validate(long sheet,Map<String,ReviewAdjustmentEvent> current,Plan plan,JsonNode input,
                          boolean registration,ReviewRuleSet rules) {
        String indicator=input.path("indicator").asText();
        var rows=plan.rows();
        if (registration) ReviewIndicatorRules.checkRegistration(rows.values());
        else ReviewIndicatorRules.checkGroup(rules,indicator,rows.values());
        // Legacy group requests cannot carry a reason. Do not let an edit reuse another actor's reason.
        if (rules.revised() && plan.legacy() && "CUSTOMER".equals(indicator)) {
            for (var row:rows.values()) {
                if ("PRAISE".equals(row.kind()) && !row.equals(current.get(row.eventKey())))
                    throw ReviewErrors.invalid("请刷新月表，填写客户书面表扬的加分原因");
            }
        }
        var confirm=input.path("confirmReplaceZero");
        if (!confirm.isMissingNode() && !confirm.isBoolean()) throw ReviewErrors.invalid("零次替换标志无效");
        String zero="ZERO:"+indicator;
        if (!plan.legacy() && current.containsKey(zero) && !rows.containsKey(zero) && !confirm.booleanValue())
            throw ReviewErrors.invalid("请先确认替换已核实零次");
        var removed=new HashSet<>(current.keySet());
        removed.remove(zero);
        removed.removeAll(rows.keySet());
        if (plan.legacy() && !removed.isEmpty())
            throw ReviewErrors.invalid("请刷新月表，逐条填写删除原因后再保存");
        if (!removed.equals(plan.removals().keySet()))
            throw ReviewErrors.invalid("删除原因须与被移除的事项一一对应");
        var added=new HashSet<>(rows.keySet());
        added.remove(zero);
        added.removeAll(current.keySet());
        if (!added.isEmpty() && mapper.exists(sheet,added)) throw ReviewErrors.invalid("事项编号已使用，请使用新编号");
    }

    private List<Change> write(long sheet,Map<String,ReviewAdjustmentEvent> current,Plan plan,boolean registration) {
        var changes=new ArrayList<Change>();
        for (var old:current.values()) {
            String key=old.eventKey();
            if (plan.rows().containsKey(key)) continue;
            String reason=old.zero()?"撤销核实零次":plan.removals().get(key);
            mapper.remove(sheet,old);
            changes.add(new Change(old.zero()?"CLEAR_ZERO":"REMOVE",key,reason,old.snapshot(registration),null));
        }
        for (var row:plan.rows().values()) {
            var old=current.get(row.eventKey());
            if (row.equals(old)) continue;
            String operation=row.zero()?"ZERO":old==null?"ADD":"EDIT";
            String description=plan.legacy() && !row.zero()?LEGACY_DESCRIPTION:row.description();
            if (old==null) mapper.add(sheet,row);
            else mapper.edit(sheet,row);
            changes.add(new Change(operation,row.eventKey(),description,old==null?null:old.snapshot(registration),row.snapshot(registration)));
        }
        return List.copyOf(changes);
    }
}

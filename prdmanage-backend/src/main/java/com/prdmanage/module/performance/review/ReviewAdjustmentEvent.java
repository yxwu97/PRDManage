package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prdmanage.module.performance.review.MonthlyReviewScorer.Event;
import java.math.BigDecimal;
import java.util.Set;

/** Candidate event including the metadata preserved by an unchanged group submission. */
public record ReviewAdjustmentEvent(String eventKey, String indicator, String kind, int quantity,
        BigDecimal recognizedPoints, String provider, String evidenceRef, String description, String status,
        long version, Long adjustmentChangeId) {
    private static final Set<String> CONTENT=Set.of("kind","quantity","recognizedPoints","provider","evidenceRef");

    public ReviewAdjustmentEvent {
        if (recognizedPoints!=null) recognizedPoints=recognizedPoints.stripTrailingZeros();
    }

    static ReviewAdjustmentEvent zero(String indicator) {
        return new ReviewAdjustmentEvent("ZERO:"+indicator,indicator,"ZERO",0,null,null,null,"核实零次","ZERO",0L,null);
    }

    boolean zero() { return "ZERO".equals(status); }

    Event value() { return new Event(kind,quantity,recognizedPoints); }

    ObjectNode snapshot(boolean registration) {
        var value=JsonNodeFactory.instance.objectNode().put("eventKey",eventKey).put("kind",kind)
                .put("quantity",quantity).put("recognizedPoints",recognizedPoints).put("provider",provider)
                .put("evidenceRef",evidenceRef).put("description",description).put("status",status)
                .put("signedPoints",registration?null:zero()?BigDecimal.ZERO:ReviewIndicatorRules.points(indicator,value()));
        if ("MANAGEMENT".equals(indicator)) value.put("scoringMode",registration?"RECORD_ONLY":"SCORED");
        return value;
    }

    static String key(JsonNode input) {
        String key=required(input,"eventKey",128);
        if (key.startsWith("ZERO:")) throw ReviewErrors.invalid("事件编号不得使用零次保留前缀");
        return key;
    }

    static String required(JsonNode input,String name,int max) {
        var value=input.path(name).textValue();
        if (value==null || value.isBlank() || value.strip().length()>max)
            throw ReviewErrors.invalid("事项字段无效："+name);
        return value.strip();
    }

    static ReviewAdjustmentEvent parse(String indicator,String key,JsonNode data,ReviewAdjustmentEvent prior,
                                       boolean legacy,String listDescription) {
        boolean fromList=listDescription!=null;
        checkFields(data,fromList,legacy);
        var count=data.path("quantity");
        if (!count.isIntegralNumber() || !count.canConvertToInt() || count.intValue()<=0)
            throw ReviewErrors.invalid("事项次数应为正整数");
        var points=data.hasNonNull("recognizedPoints")?ReviewAdjustmentDecision.decimal(data.get("recognizedPoints")):null;
        var department=required(data,"provider",200);
        var reference=required(data,"evidenceRef",512);
        if (!legacy && (department.length()>100 && (prior==null || !department.equals(prior.provider()))
                || reference.length()>200 && (prior==null || !reference.equals(prior.evidenceRef()))))
            throw ReviewErrors.invalid("新增或修改的提供部门限 100 字、依据编号限 200 字");

        String description=prior==null?null:prior.description();
        if (fromList) description=listDescription;
        else if (data.hasNonNull("description")) description=required(data,"description",500);
        var row=new ReviewAdjustmentEvent(key,indicator,required(data,"kind",32),count.intValue(),points,
                department,reference,description,"VERIFIED",prior==null?0:prior.version(),
                prior==null?null:prior.adjustmentChangeId());
        if (!legacy && !fromList && !row.equals(prior) && !data.hasNonNull("description"))
            throw ReviewErrors.invalid("新增或修改的事项必须填写说明");
        return row;
    }

    private static void checkFields(JsonNode data,boolean fromList,boolean legacy) {
        if (!data.isObject()) throw ReviewErrors.invalid("请填写事项内容");
        data.fieldNames().forEachRemaining(field -> {
            if (CONTENT.contains(field)) return;
            if (!fromList && ("eventKey".equals(field) || !legacy && "description".equals(field))) return;
            throw ReviewErrors.invalid("事项包含不允许提交的字段");
        });
    }
}

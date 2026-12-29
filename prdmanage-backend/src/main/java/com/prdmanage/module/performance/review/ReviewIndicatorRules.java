package com.prdmanage.module.performance.review;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import com.prdmanage.module.performance.review.MonthlyReviewScorer.Event;

final class ReviewIndicatorRules {
    private ReviewIndicatorRules() {}

    private static final Map<String, Integer> POINTS = Map.of(
        "STANDARD/VIOLATION",-3, "MANAGEMENT/VIOLATION",-2, "TRAINING/EXTRA",2,
        "TRAINING/MISSED",-5, "TRAINING/PLANNED",0, "CUSTOMER/GENERAL",-1,
        "CUSTOMER/SERIOUS",-2, "CUSTOMER/MAJOR",-5);

    static void checkRegistration(Collection<ReviewAdjustmentEvent> rows) {
        if (rows.size()>500) throw ReviewErrors.invalid("单项最多录入 500 条事项");
        for (var row:rows) {
            if (!"VIOLATION".equals(row.kind()) || row.quantity()<1 || row.recognizedPoints()!=null)
                throw ReviewErrors.invalid("组员人员管理只登记未执行次数");
        }
    }

    static void checkGroup(ReviewRuleSet rules,String indicator,Collection<ReviewAdjustmentEvent> rows) {
        if (rows.size()>500) throw ReviewErrors.invalid("单项最多录入 500 条事项");
        var events=rows.stream().filter(row->!row.zero()).map(ReviewAdjustmentEvent::value).toList();
        var result=rules.manual(indicator,BigDecimal.ZERO,events,events.size()!=rows.size());
        BigDecimal max=new BigDecimal("999999.99");
        if (result.bonus().compareTo(max)>0 || result.deduction().compareTo(max)>0)
            throw ReviewErrors.invalid("奖扣分值超出存储范围，请核对事项次数");
    }

    static BigDecimal points(String indicator, Event event) {
        String key = indicator + "/" + event.kind();
        var recognized = event.recognizedPoints();
        if ("CUSTOMER/PRAISE".equals(key) || "PROPOSAL/PROPOSAL".equals(key)) {
            int min = "CUSTOMER".equals(indicator) ? 2 : 0;
            if (event.quantity()!=1 || recognized==null || recognized.stripTrailingZeros().scale()>2
                    || recognized.compareTo(BigDecimal.valueOf(min))<0
                    || recognized.compareTo(BigDecimal.valueOf(5))>0)
                throw ReviewErrors.invalid("请按规定范围逐项认定分值");
            return recognized;
        }
        Integer points = POINTS.get(key);
        if (points==null || recognized!=null || event.quantity()<1) throw ReviewErrors.invalid("指标与事件不匹配");
        return BigDecimal.valueOf((long)points * event.quantity());
    }
}

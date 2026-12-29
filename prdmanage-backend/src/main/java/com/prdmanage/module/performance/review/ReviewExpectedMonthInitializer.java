package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.module.system.OperationAudit;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Run after singleton creation and before the web server or background jobs can accept work. */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(name="prdmanage.normal-web",havingValue="true")
final class ReviewExpectedMonthInitializer implements SmartInitializingSingleton {
    private final ReviewPeriodMapper periods;
    private final ReviewTypes dates;
    private final OperationAudit audit;
    private final TransactionTemplate tx;
    private final java.time.LocalDate scoringFrom;

    ReviewExpectedMonthInitializer(ReviewPeriodMapper periods,ReviewTypes dates,OperationAudit audit,
                                   PlatformTransactionManager transactions,
            @org.springframework.beans.factory.annotation.Value("${prdmanage.review.scoring-from:}") String scoringFrom) {
        this.scoringFrom=scoringFrom.isBlank()?null:dates.month(scoringFrom);
        this.periods=periods;
        this.dates=dates;
        this.audit=audit;
        this.tx=new TransactionTemplate(transactions);
    }

    @Override public void afterSingletonsInstantiated() {
        tx.executeWithoutResult(status -> {
            var cut=periods.lockCutover();
            if (scoringFrom!=null && cut.scoringFromMonth()!=null && !scoringFrom.equals(cut.scoringFromMonth()))
                throw ReviewErrors.conflict("加减分启用月与已登记月份不一致");
            if (scoringFrom!=null && cut.scoringFromMonth()==null) {
                if (!periods.initializeScoringMonth(scoringFrom)) throw ReviewErrors.conflict("加减分启用月登记冲突");
                audit.record(null,"REVIEW_CUTOVER",1,"ENABLE_SCORING_V3",
                        JsonNodeFactory.instance.objectNode().put("scoringFromMonth",scoringFrom.toString())
                                .put("version",Long.toString(cut.version()+1)));
                cut=periods.lockCutover();
            }
            if (cut.expectedFromMonth()!=null) return;
            var month=dates.current();
            if (!periods.initializeExpectedMonth(month)) throw ReviewErrors.conflict("预计日期启用月登记冲突");
            audit.record(null,"REVIEW_CUTOVER",1,"ENABLE_EXPECTED_DATE",
                    JsonNodeFactory.instance.objectNode().put("expectedFromMonth",month.toString())
                            .put("version",Long.toString(cut.version()+1)));
        });
    }
}

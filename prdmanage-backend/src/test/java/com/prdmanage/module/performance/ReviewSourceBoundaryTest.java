package com.prdmanage.module.performance;

import com.prdmanage.module.performance.review.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
class ReviewSourceBoundaryTest {
    @Autowired JdbcClient db;
    @Autowired PlatformTransactionManager manager;
    @Autowired ReviewInputService inputs;
    @DynamicPropertySource static void isolate(DynamicPropertyRegistry props) { PerformanceIntegrationTest.isolation(props); }

    @Test void staleCoverageCannotPublishAndFrozenRdChangesAreRecordedOnlyOnce() {
        var tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        var cutoff=java.time.LocalDate.of(2025,9,30);
        var before=inputs.load(cutoff).marks().toString();
        assertThat(db.sql("SELECT DATABASE()").query(String.class).single()).isEqualTo("prdmanage_performance_it");
        assertThat(db.sql("SELECT COUNT(*) FROM t_review_period WHERE month='2025-09-01'").query(Integer.class).single()).isZero();
        tx.executeWithoutResult(s->{
            ReviewSourceLock.lock(db);
            db.sql("INSERT INTO t_review_coverage VALUES('COM04',907321,?,'UNKNOWN',NULL,NULL,UTC_TIMESTAMP(3))").param(cutoff).update();
            db.sql("INSERT INTO t_review_period(month,cutoff_date,revision,state) VALUES('2025-09-01',?,1,'FROZEN')").param(cutoff).update();
            db.sql("""
                INSERT INTO t_review_input(month,revision,source_type,source_key,source_version,state,overdue_days,reason)
                VALUES ('2025-09-01',1,'RD_TASK','907321','1','INCLUDED',0,'fixture')
                """).update();
        });
        try {
            assertThatThrownBy(()->tx.executeWithoutResult(s->inputs.verify(cutoff,before)))
                .isInstanceOf(com.prdmanage.common.ApiException.class);
            for(int i=0;i<2;i++) tx.executeWithoutResult(s->ReviewSourceLock.rd(db,907321L));
            assertThat(db.sql("SELECT COUNT(*) FROM t_review_rd_difference WHERE month='2025-09-01' AND task_id=907321")
                .query(Integer.class).single()).isOne();
            assertThat(db.sql("SELECT state FROM t_review_period WHERE month='2025-09-01'").query(String.class).single()).isEqualTo("FROZEN");
        } finally {
            tx.executeWithoutResult(s->{
                db.sql("DELETE FROM t_review_rd_difference WHERE month='2025-09-01' AND task_id=907321").update();
                db.sql("DELETE FROM t_review_input WHERE month='2025-09-01' AND source_type='RD_TASK' AND source_key='907321'").update();
                db.sql("DELETE FROM t_review_period WHERE month='2025-09-01' AND state='FROZEN' AND revision=1").update();
                db.sql("DELETE FROM t_review_coverage WHERE cutoff_date=? AND workflow_type='COM04' AND run_id=907321").param(cutoff).update();
            });
        }
    }

    @Autowired com.prdmanage.module.issue.OaSyncRunMapper runs;
    @Autowired ReviewCoverageReconciler coverage;

    @Test void finalCheckBlocksChangesUntilCommit() throws Exception {
        assertSerialized(()->runs.finish(907321L,null));
        assertSerialized(()->coverage.finished("COM04",907321L));
        assertSerialized(()->ReviewSourceLock.rd(db,907321L));
    }

    private void assertSerialized(Runnable change) throws Exception {
        var tx=new TransactionTemplate(manager);
        var cutoff=java.time.LocalDate.of(2026,10,31);
        var started=new CountDownLatch(1);
        try(var pool=Executors.newSingleThreadExecutor()) {
            var pending=tx.execute(s->{
                inputs.verify(cutoff,inputs.load(cutoff).marks().toString());
                var writer=pool.submit(()->tx.executeWithoutResult(other->{
                    started.countDown();
                    change.run();
                    other.setRollbackOnly();
                }));
                try {
                    assertThat(started.await(5,TimeUnit.SECONDS)).isTrue();
                    assertThatThrownBy(()->writer.get(300,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                } catch(InterruptedException e){throw new AssertionError(e);}
                return writer;
            });
            pending.get(5,TimeUnit.SECONDS);
        }
    }
}

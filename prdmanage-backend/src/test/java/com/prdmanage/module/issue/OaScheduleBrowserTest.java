package com.prdmanage.module.issue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.file.*;
import java.time.*;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Isolated browser runner. The test drives the real job without exposing any clock-control HTTP route. */
@EnabledIfEnvironmentVariable(named="PRD_OA_CLOCK_IT",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={
    "server.port=28057","server.address=127.0.0.1","prdmanage.auth.session-ttl=72h",
    "prdmanage.oa-sync.allowed-urls=http://127.0.0.1:28997/TuShu/getWorkflowInfo",
    "PRD_OA_SCHEDULER_ENABLED=true","PRD_REVIEW_REFRESH_ENABLED=false"
})
@Import(OaScheduleIntegrationTest.Config.class)
@DirtiesContext
class OaScheduleBrowserTest {
    @Autowired JdbcClient db;
    @Autowired OaScheduleIntegrationTest.TestClock clock;
    @Autowired OaScheduleCoordinator job;
    @Autowired OaScheduleService service;

    @DynamicPropertySource static void guard(DynamicPropertyRegistry r) {
        assertThat(System.getenv("PRD_DB_NAME")).isEqualTo("prdmanage_oa_it");
        assertThat(System.getenv("PRD_JDBC_URL")).isNull();
        assertThat(System.getenv("PRD_DB_HOST")).isEqualTo("127.0.0.1");
        assertThat(System.getenv("PRD_REDIS_HOST")).isEqualTo("127.0.0.1");
        assertThat(System.getenv("PRD_DB_PORT")).isEqualTo("23857");
        assertThat(System.getenv("PRD_REDIS_PORT")).isEqualTo("26857");
    }

    @Test @Timeout(150)
    void twoDaysFromSettingsPage() throws Exception {
        assertThat(db.sql("SELECT DATABASE()").query(String.class).single()).isEqualTo("prdmanage_oa_it");
        assertThat(service.get().enabled()).isFalse();
        LocalDate day=db.sql("SELECT COALESCE(MAX(business_date),DATE('2026-12-20')) FROM t_oa_schedule_round")
                .query(LocalDate.class).single().plusDays(1);
        // Browser session expiry uses the machine clock, even when the server clock is simulated.
        LocalDate tomorrow=LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1);
        LocalDate firstDay=day.isBefore(tomorrow)?tomorrow:day;
        clock.at(firstDay,29);
        String account="sc"+UUID.randomUUID().toString().substring(0,8);
        String password=UUID.randomUUID().toString();
        db.sql("""
            INSERT INTO t_user(user_no,display_name,department_id,password_hash,status,is_system_admin,create_time,update_time)
            SELECT ?, '计划验收', id, ?, 'ACTIVE', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
            FROM t_department WHERE dept_no='ROOT'
            """).params(account,new BCryptPasswordEncoder().encode(password)).update();
        Path script=Path.of(System.getenv("PRD_OA_E2E_DIR"),"oa-schedule.cjs");
        var runner=new ProcessBuilder("node",script.toString()).redirectErrorStream(true);
        var env=runner.environment();
        env.keySet().removeIf(k->k.startsWith("PRD_") && !java.util.Set.of(
                "PRD_OA_CLOCK_IT","PRD_OA_CACHE_DIR","PRD_DB_NAME","PRD_DB_PORT","PRD_REDIS_PORT").contains(k));
        env.put("PRD_TEST_USER",account);
        env.put("PRD_DEMO_CRED",password);
        env.put("PRD_API_URL","http://127.0.0.1:28057");
        Process browser=runner.start();
        boolean passed=false;
        int days=0;
        boolean disabledChecked=false;
        try(var commands=browser.inputReader();var reply=browser.outputWriter()) {
            for(String line;(line=commands.readLine())!=null;) {
                if ("PASSED".equals(line)) passed=true;
                else if (line.equals("FIRST_DAY") || line.equals("SECOND_DAY")) {
                    assertThat(line).isEqualTo(days==0?"FIRST_DAY":"SECOND_DAY");
                    LocalDate current=firstDay.plusDays(days++);
                    clock.at(current,30);
                    // No explicit tick or browser session until the background thread finishes.
                    await().atMost(Duration.ofSeconds(30)).until(()->{
                        var latest=service.get().latestRound();
                        return latest!=null && current.equals(latest.businessDate()) && latest.finishedAt()!=null;
                    });
                    job.tick();
                    job.tick();
                    assertThat(db.sql("SELECT COUNT(*) FROM t_oa_schedule_round WHERE business_date=?")
                            .param(current).query(Integer.class).single()).isOne();
                    long id=db.sql("SELECT id FROM t_presales_support WHERE workflow_type='COM04' AND support_no=?")
                            .param(account+"-3").query(Long.class).single();
                    reply.write("DONE "+id+" "+current+"\n");
                    reply.flush();
                } else if ("DISABLED_DAY".equals(line)) {
                    assertThat(days).isEqualTo(2);
                    assertThat(service.get().enabled()).isFalse();
                    clock.at(firstDay.plusDays(2),30);
                    await().during(Duration.ofSeconds(12)).atMost(Duration.ofSeconds(18)).until(()->
                            db.sql("SELECT COUNT(*) FROM t_oa_schedule_round WHERE business_date>=?")
                                    .param(firstDay).query(Integer.class).single()==2);
                    disabledChecked=true;
                    reply.write("NO_ROUND\n");
                    reply.flush();
                } else System.out.println(line);
            }
            assertThat(browser.waitFor(10,TimeUnit.SECONDS)).isTrue();
            assertThat(browser.exitValue()).isZero();
            assertThat(passed).isTrue();
            assertThat(disabledChecked).isTrue();
            assertThat(days).isEqualTo(2);
            assertThat(db.sql("SELECT COUNT(*) FROM t_issue_oa_source WHERE danh=?")
                    .param(account+"-3").query(Integer.class).single()).isOne();
            assertThat(db.sql("SELECT COUNT(*) FROM t_presales_support WHERE support_no=?")
                    .param(account+"-3").query(Integer.class).single()).isEqualTo(4);
            assertThat(db.sql("SELECT title FROM t_presales_support WHERE workflow_type='COM04' AND support_no=?")
                    .param(account+"-3").query(String.class).single()).isEqualTo("人工修订");
            assertThat(service.get().enabled()).isFalse();
        } finally {
            if (browser.isAlive()) browser.destroy();
        }
    }
}

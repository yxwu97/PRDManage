package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.*;
import com.prdmanage.module.performance.review.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties="prdmanage.review.grants=9651001:RATING,9651001:FEEDBACK,9651001:SELF_CONFIRMATION,9651001:APPROVAL")
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT",matches="true")
@DirtiesContext
class ReviewLiveContractTest extends ReviewAdjustmentFixture {
    @Test void rolePendingStaysVisibleAcrossMonthBoundaryAndClearsEvenWithoutNewRevision() throws Exception {
        String root="/api/performance/reviews";
        String prefix=root+"/2025-05";
        db.update("""
            INSERT INTO t_review_line(sheet_id,indicator,ordinal,category,title,status)
            VALUES(?,'SUPPORT',1,'技术支持','技术支持','PENDING')
            """,MEMBER);
        var paths=List.of(prefix+"/refresh-status",root+"?month=2025-05",prefix+"/users/"+MEMBER+"?revision=3",
                prefix+"/adjustments",prefix+"/users/"+MEMBER+"/lines/SUPPORT?revision=3");
        pendingTransfer();
        String stamp=null;
        for (boolean pending:new boolean[]{true,false}) {
            var status=read(paths.get(0));
            assertThat(status.required("accessStamp").asText()).isNotEqualTo(stamp);
            stamp=status.required("accessStamp").asText();
            for (var path:paths) {
                var response=read(path);
                assertThat(response.required("revision").asText()).isEqualTo("3");
                assertThat(response.required("roleRefreshPending").booleanValue()).isEqualTo(pending);
                assertThat(response.path("live").isNull()).isTrue();
                assertThat(response.required("periodVersion")).isEqualTo(status.required("periodVersion"));
                if (response.has("accessStamp")) assertThat(response.get("accessStamp").asText()).isEqualTo(stamp);
                if (!path.equals(paths.get(0))) assertThat(response.required("cutoffDate").asText()).isEqualTo("2025-05-31");
            }
            db.update("UPDATE t_review_assignment SET role_id=-101 WHERE effective_month='2025-05-01' AND user_id=?",MEMBER);
            db.update("UPDATE t_review_refresh SET applied_role_seq=role_seq,state='CURRENT' WHERE month='2025-05-01'");
        }
    }

    @Test void distinguishPublishedEmptyRosterFromAFilterWithoutMatches() throws Exception {
        String path="/api/performance/reviews?month=2025-05";
        assertThat(read(path+"&q=unknown").required("emptyRoster").asBoolean()).isFalse();
        db.update("UPDATE t_review_member SET in_roster=0 WHERE month='2025-05-01'");
        var result=read(path);
        assertThat(result.required("emptyRoster").asBoolean()).isTrue();
        assertThat(read("/api/performance/reviews/2025-05/adjustments").required("emptyReason").asText())
                .isEqualTo("EMPTY_ROSTER");
        assertThat(result.required("revision").asText()).isEqualTo("3");
        assertThat(result.at("/page/total").asInt(-1)).isZero();
    }

    @Test void currentMonthPreservesPublishedResultsDuringFailedAndBlockedRoleRefreshes() throws Exception {
        db.update("INSERT INTO t_review_period(month,cutoff_date,revision,rule_version) VALUES('2025-06-01','2025-06-30',1,'1')");
        db.update("""
            INSERT INTO t_review_member(month,user_id,role_id,department_id,display_name,scope_kind)
            SELECT '2025-06-01',user_id,role_id,department_id,display_name,scope_kind FROM t_review_member
            WHERE month='2025-05-01' AND user_id=9651002
            """);
        db.update("""
            INSERT INTO t_review_sheet(id,month,user_id,role_id,revision,state)
            VALUES(9651099,'2025-06-01',9651002,-102,1,'PENDING')
            """);
        db.update("""
            INSERT INTO t_review_line(sheet_id,indicator,ordinal,category,title,status)
            VALUES(9651099,'SUPPORT',1,'技术支持','技术支持','PENDING')
            """);
        db.update("""
            INSERT INTO t_review_refresh(month,role_seq,applied_role_seq,published_revision,last_success_at)
            VALUES('2025-06-01',1,0,1,'2025-06-30 08:00:00')
            """);
        String root="/api/performance/reviews";
        String prefix=root+"/2025-06";
        var paths=List.of(root+"?month=2025-06",prefix+"/adjustments",prefix+"/users/9651002?revision=1",
                prefix+"/users/9651002/lines/SUPPORT?revision=1");
        for (var state:List.of("RUNNING","FAILED","BLOCKED","CURRENT")) {
            db.update("UPDATE t_review_refresh SET state=?,attempt_seq=attempt_seq+1 WHERE month='2025-06-01'",state);
            var status=read(prefix+"/refresh-status");
            assertThat(status.at("/live/state").asText()).isEqualTo(state.equals("CURRENT")?"WAITING":state);
            assertThat(status.at("/live/lastSuccessAt").isTextual()).isTrue();
            for (var path:paths) {
                var result=read(path);
                assertThat(result.required("revision").asText()).isEqualTo("1");
                assertThat(result.required("periodVersion")).isEqualTo(status.required("periodVersion"));
                assertThat(result.required("live")).isEqualTo(status.required("live"));
                assertThat(result.required("roleRefreshPending").asBoolean()).isTrue();
                assertThat(result.required("cutoffDate").asText()).isEqualTo("2025-06-30");
            }
        }
        db.update("UPDATE t_review_refresh SET applied_role_seq=role_seq WHERE month='2025-06-01'");
        var aligned=read(root+"?month=2025-06");
        assertThat(aligned.required("revision").asText()).isEqualTo("1");
        assertThat(aligned.required("roleRefreshPending").asBoolean()).isFalse();
        assertThat(aligned.at("/live/state").asText()).isEqualTo("CURRENT");
    }

    @TestConfiguration static class TestTime {
        @Bean @Primary BusinessClock fixedClock() {
            return new BusinessClock() {
                @Override public LocalDate businessDate() { return LocalDate.of(2025,6,30); }
            };
        }
    }

    @Autowired ReviewFeedbackService feedback;

    @Test void defaultStatusUsesBusinessClockAndSameAuthorizationAsExplicitMonth() throws Exception {
        String root="/api/performance/reviews";
        String current=root+"/current/refresh-status";
        var status=read(current);
        assertThat(status.required("month").asText()).isEqualTo("2025-06");
        assertThat(status.required("serverMonth")).isEqualTo(status.get("month"));
        assertThat(status).isEqualTo(read(root+"/2025-06/refresh-status"));
        reject(root+"/invalid/refresh-status",422);
        authenticate(LEAD);
        db.update("DELETE FROM t_review_assignment WHERE user_id=?",LEAD.id());
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012");
        reject(current,403);
        reject(root+"/2025-06/refresh-status",403);
    }

    @Test void readersSeeSameEmptyMonthWithoutStartingCalculation() throws Exception {
        String root="/api/performance/reviews";
        var status=read(root+"/2025-06/refresh-status");
        assertThat(status.path("live").path("state").asText()).isEqualTo("WAITING");
        assertThat(status.has("pendingCount")).isFalse();
        assertThat(status.has("page")).isFalse();
        assertThat(status.path("accessStamp").asText()).isNotBlank();
        for (String path:List.of(root+"?month=2025-06",root+"/2025-06/adjustments")) {
            var result=read(path);
            assertThat(result.path("serverMonth").asText()).isEqualTo("2025-06");
            assertThat(result.path("live")).isEqualTo(status.path("live"));
            assertThat(result.path("revision").isNull()).isTrue();
            assertThat(result.path("page").path("total").asInt(-1)).isZero();
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_period WHERE month='2025-06-01'",Integer.class)).isZero();
        assertThat(read(root+"/2025-07/refresh-status").path("live").isNull()).isTrue();
        assertThat(read(root+"/2025-05/refresh-status").path("revision").asText()).isEqualTo("3");
        assertThat(read(root+"/2025-05/refresh-status").path("live").isNull()).isTrue();
        reject(root+"/2025-05/users/"+MEMBER+"?revision=1",409);
        authenticate(LEAD);
        String path=root+"/2025-05/refresh-status";
        String stamp=read(path).path("accessStamp").asText();
        db.update("DELETE FROM t_review_assignment WHERE user_id=?",LEAD.id());
        assertThat(read(path).path("accessStamp").asText()).isNotEqualTo(stamp);
        db.update("DELETE FROM t_role_permission WHERE role_id=9651012");
        reject(path,403);
    }

    @Test void currentMonthBlocksAllFourBeforeRecordingAnyReceipt() {
        for(String key:List.of("rating","feedback","selfConfirmation","approval")) {
            var body=JsonNodeFactory.instance.objectNode().put("requestId","blocked-"+key)
                    .put("revision","1").put("version","0").put(key,"确认");
            assertThatThrownBy(()->feedback.save(ADMIN,LocalDate.of(2025,6,1),ADMIN.id(),body))
                    .isInstanceOfSatisfying(ApiException.class,e->{
                        assertThat(e.status().value()).isEqualTo(409);
                        assertThat(e.errorCode()).isEqualTo("REVIEW_MONTH_OPEN");
                    });
            assertThatThrownBy(()->feedback.save(LEAD,LocalDate.of(2025,6,1),LEAD.id(),body))
                    .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.status().value()).isEqualTo(403));
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM t_review_write_request WHERE request_id LIKE 'blocked-%'",
                Integer.class)).isZero();
    }
}

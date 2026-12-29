package com.prdmanage.module.performance;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.assertThat;

/** T054/T057. Run with the backend's test fixtures in the guarded performance IT database. */
@EnabledIfEnvironmentVariable(named="PRD_PERFORMANCE_IT", matches="true")
class ReviewTotalProbeTest extends ReviewAdjustmentEventFixture {
    private static final String REVIEWS = "/api/performance/reviews";

    private void prepareInputs() {
        db.update("UPDATE t_review_cutover SET scoring_from_month=? WHERE id=1", MONTH);
        // A prior unassigned sheet makes this person's unresolved roster issue survive assignment.
        db.update("UPDATE t_review_member SET roster_verified=0 WHERE month=? AND user_id=?", MONTH, RD_MEMBER);
        db.update("""
            INSERT INTO t_review_sheet(month,user_id,role_id,revision,state)
            VALUES(?,?,NULL,2,'PENDING')
            """, MONTH, RD_MEMBER);

        // Four support orders and two R&D tasks each have 31 late days in May.
        db.update("""
            INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
            VALUES(9651020,9651001,'{}','SUCCEEDED','DONE','2025-05-31','2025-05-31')
            """);
        for (int i=1; i<=4; i++) {
            db.update("""
                INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,
                    plan_on,completed_at,completion_field,digest,quality,owner_ids,expected_state)
                VALUES('SER01',?,?,9651020,'2025-05-31','06任务关闭','2025-04-30',
                    '2025-05-31','TJRQ05D',?,'DONE',?,'VALUE')
                """, "total-"+i, 9651040+i, "total-"+i, "["+MEMBER+"]");
        }
        db.update("""
            INSERT INTO t_review_observation
            SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact WHERE run_id=9651020
            """);
        db.update("""
            INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
            VALUES(9651200,'TOTAL-P','总分样本',9651002,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS','2025-04-01',NOW())
            """);
        for (int i=1; i<=2; i++) {
            db.update("""
                INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,create_time,update_time)
                VALUES(?,9651200,?,'逾期任务','ON_HOLD','2025-04-30','2025-04-01',NOW())
                """, 9651200+i, "TOTAL-"+i);
            db.update("INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES(?,'OWNER',?,NOW())",
                    9651200+i, Long.parseLong(MEMBER));
        }
    }

    private void check(String user, String expected, String support, String rd) throws Exception {
        String revision = revision();
        var list = read(REVIEWS+"?month=2025-05");
        assertThat(list.path("revision").asText()).isEqualTo(revision);
        assertThat(list.path("ruleVersion").asText()).isEqualTo("3");
        assertThat(list.path("periodState").asText()).isEqualTo("PENDING");
        var rows = new ArrayList<JsonNode>();
        for (var row : list.at("/page/items")) {
            if (user.equals(row.path("userId").asText())) rows.add(row);
        }
        assertThat(rows).hasSize(1);
        var sheet = read(REVIEWS+"/2025-05/users/"+user+"?revision="+revision);
        String state = expected==null ? "PENDING" : "READY";
        for (var result : List.of(rows.getFirst(), sheet)) {
            assertThat(result.path("state").asText()).isEqualTo(state);
            if (expected==null) assertThat(result.required("total").isNull()).isTrue();
            else score(result.required("total"), expected);
            score(result.at("/scores/SUPPORT"), support);
            score(result.at("/scores/RD"), rd);
        }
        var stored = db.queryForObject("""
            SELECT total FROM t_review_sheet WHERE month=? AND user_id=? AND revision=? AND state=?
            """, BigDecimal.class, MONTH, user, revision, state);
        if (expected==null) assertThat(stored).isNull();
        else assertThat(stored).isEqualByComparingTo(expected);
    }

    private static void score(JsonNode value, String expected) {
        assertThat(value.isNumber()).as("numeric score %s", expected).isTrue();
        assertThat(value.decimalValue()).isEqualByComparingTo(expected);
    }

    @Test void pendingMonthDistinguishesReadyZeroFromPendingNullWithScoredLines() throws Exception {
        prepareInputs();
        refresh();
        check(RD_MEMBER, null, "20", "50");
        check(MEMBER, "30", "0", "0");
        add(MEMBER, "STANDARD", item("VIOLATION",5), false);
        add(MEMBER, "TRAINING", item("MISSED",1), false);
        add(MEMBER, "CUSTOMER", item("MAJOR",2), false);
        check(MEMBER, "0", "0", "0");
        check(RD_MEMBER, null, "20", "50");
    }
}

package com.prdmanage.module.issue;

import com.prdmanage.module.issue.IssueTypes.HistoricalDateCandidate;
import com.prdmanage.module.issue.IssueTypes.Status;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class IssueHistoricalDateMapper {
    private static final String FIELDS = """
            id, issue_no, title, status, proposed_on, closed_on, required_completion_date,
            expected_completion_date, actual_completion_date, version
            """;
    private static final String ELIGIBILITY = """
            status = 'CLOSED' AND proposed_on <= :cutoffDate
            AND (actual_completion_date IS NULL OR expected_completion_date IS NULL)
            """ + " AND NOT " + IssueMapper.HAS_OA_SOURCE;
    private final JdbcClient jdbc;

    IssueHistoricalDateMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<DateRow> candidates(LocalDate cutoff, long offset, int size) {
        return jdbc.sql("SELECT " + FIELDS + ", NULL AS description, FALSE AS has_oa_source FROM t_issue WHERE " + ELIGIBILITY
                        + " ORDER BY id LIMIT :limit OFFSET :offset")
                .param("cutoffDate", cutoff).param("limit", size).param("offset", offset)
                .query(DateRow.class).list();
    }

    int countCandidates(LocalDate cutoff) {
        return jdbc.sql("SELECT COUNT(*) FROM t_issue WHERE " + ELIGIBILITY)
                .param("cutoffDate", cutoff).query(Integer.class).single();
    }

    List<DateRow> lockMatching(LocalDate cutoff) {
        return lock(ELIGIBILITY).param("cutoffDate", cutoff).query(DateRow.class).list();
    }

    List<DateRow> lockSelected(Collection<Long> ids) {
        return lock("id IN (:ids)").param("ids", ids).query(DateRow.class).list();
    }

    private JdbcClient.StatementSpec lock(String predicate) {
        return jdbc.sql("SELECT " + FIELDS + ", description, " + IssueMapper.HAS_OA_SOURCE
                + " AS has_oa_source FROM t_issue FORCE INDEX (PRIMARY) WHERE "
                + predicate + " ORDER BY id FOR UPDATE");
    }

    void update(HistoricalDateCandidate dates, String description, LocalDateTime now) {
        int updated = jdbc.sql("""
                UPDATE t_issue SET actual_completion_date=:actualDate, expected_completion_date=:expectedDate,
                    description=:description, update_time=:now, version=version+1
                WHERE id=:id AND version=:version
                """).param("actualDate", dates.targetActualCompletionDate())
                .param("expectedDate", dates.targetExpectedCompletionDate()).param("description", description)
                .param("now", now).param("id", dates.id()).param("version", dates.version()).update();
        if (updated != 1) throw IssueChecks.versionConflict();
    }

    record DateRow(long id, String issueNo, String title, Status status, LocalDate proposedOn, LocalDate closedOn,
                   LocalDate requiredCompletionDate, LocalDate expectedCompletionDate, LocalDate actualCompletionDate,
                   long version, String description, boolean hasOaSource) {
    }
}

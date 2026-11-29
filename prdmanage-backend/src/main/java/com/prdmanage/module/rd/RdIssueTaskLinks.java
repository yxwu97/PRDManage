package com.prdmanage.module.rd;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RdIssueTaskLinks {
    private final JdbcClient jdbc;

    RdIssueTaskLinks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Call while holding the source issue's exclusive row lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<String> lockDerivedTaskNumbers(long issueId) {
        return jdbc.sql("""
                SELECT task_no FROM t_rd_task WHERE source_issue_id=:id ORDER BY id FOR SHARE
                """).param("id", issueId).query(String.class).list();
    }
}

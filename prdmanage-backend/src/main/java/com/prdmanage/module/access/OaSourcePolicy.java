package com.prdmanage.module.access;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Manual writes only. Resolve the actual source by foreign key, never by a request field. */
public final class OaSourcePolicy {
    private static final Logger LOG = LoggerFactory.getLogger(OaSourcePolicy.class);

    private OaSourcePolicy() {}

    public static ApiException readOnly() {
        return new ApiException(HttpStatus.CONFLICT, "OA_SOURCE_READ_ONLY", "OA 同步数据仅可查看");
    }

    public static void requireManual(boolean hasOaSource) {
        if (hasOaSource) throw readOnly();
    }

    /** Recheck visibility after acquiring the issue lock. The flag comes from IssueMapper.Stored. */
    public static void requireLockedIssue(ObjectAccessService access, CurrentUser actor, long id,
                                          long expected, long actual, boolean hasOaSource) {
        access.requireReadable(actor, new ObjectKey(TargetType.ISSUE, id));
        requireManual(hasOaSource);
        if (expected != actual) {
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "工单已更新，请重新读取");
        }
    }

    /** Called by the support mapper after access checks. Recheck under the business row lock before writing. */
    public static void requireSupportWritable(JdbcClient jdbc, long id) {
        int source = jdbc.sql("""
                SELECT COALESCE(MAX(CASE WHEN src.workflow_type=s.workflow_type AND TRIM(src.danh)<>''
                                        THEN 1 ELSE 2 END),0)
                FROM t_presales_oa_source src LEFT JOIN t_presales_support s ON s.id=src.support_id
                WHERE src.support_id=?
                """).param(id).query(Integer.class).single();
        if (source == 2) LOG.warn("Inconsistent OA support source for support id={}", id);
        requireManual(source != 0);
    }
}

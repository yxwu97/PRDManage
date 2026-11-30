package com.prdmanage.module.issue;

import com.prdmanage.module.sequence.SequenceKey;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OaIssueReferenceMapper {
    enum Kind {
        PERSON("t_user", "user_no", "display_name", "status = 'ACTIVE'",
                "status = 'ACTIVE' AND password_hash IS NOT NULL", "OA-U-", null),
        PROJECT("t_integration_project", "project_no", "name", "archived_at IS NULL", "FALSE", "OA-P-", SequenceKey.OA_PROJECT),
        HARDWARE("t_product", "product_no", "name", "status = 'ACTIVE'", "FALSE", "OA-H-", SequenceKey.OA_HARDWARE);

        final String table;
        final String number;
        final String name;
        final String usable;
        final String active;
        final String legacyPrefix;
        final SequenceKey sequence;

        Kind(String table, String number, String name, String usable, String active, String legacyPrefix,
             SequenceKey sequence) {
            this.table = table;
            this.number = number;
            this.name = name;
            this.usable = usable;
            this.active = active;
            this.legacyPrefix = legacyPrefix;
            this.sequence = sequence;
        }

        String select() {
            String aliases = this == PROJECT ? "oa_customer_names" : "NULL";
            return "SELECT id," + number + " AS number," + name + " AS name," + usable + " AS usable,"
                    + active + " AS active," + aliases + " AS oa_customer_names FROM " + table;
        }
    }

    record Candidate(long id, String number, String name, boolean usable, boolean active, String oaCustomerNames) {}
    record ProjectStamp(long rowCount, long maxId, BigDecimal versionSum) {}
    record Model(long id, long productId, String modelNo) {}

    private final JdbcClient jdbc;

    OaIssueReferenceMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Candidate> all(Kind kind) {
        return jdbc.sql(kind.select()).query(Candidate.class).list();
    }

    void lockProjectCreation() {
        jdbc.sql("SELECT next_value FROM t_number_sequence WHERE sequence_key='OA_PROJECT' FOR UPDATE")
                .query(Long.class).single();
    }

    ProjectStamp projectStamp() {
        return jdbc.sql("""
                SELECT COUNT(*) AS row_count,COALESCE(MAX(id),0) AS max_id,COALESCE(SUM(version),0) AS version_sum
                FROM t_integration_project
                """).query(ProjectStamp.class).single();
    }

    List<Candidate> exact(Kind kind, String name) {
        return jdbc.sql(kind.select() + " WHERE " + kind.name + "=:name")
                .param("name", name).query(Candidate.class).list();
    }

    Candidate byNumber(Kind kind, String number) {
        return jdbc.sql(kind.select() + " WHERE " + kind.number + "=:number")
                .param("number", number).query(Candidate.class).optional().orElse(null);
    }

    Candidate byCurrentOrLegacyNumber(Kind kind, String number) {
        var current = byNumber(kind, number);
        if (current != null) return current;
        return jdbc.sql(kind.select() + " WHERE id=(SELECT object_id FROM t_legacy_archive_number"
                        + " WHERE object_kind=:kind AND old_no=:number)")
                .param("kind", kind.name()).param("number", number).query(Candidate.class).optional().orElse(null);
    }

    List<Candidate> byIds(Kind kind, List<Long> ids, boolean lock) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql(kind.select() + " WHERE id IN (:ids) ORDER BY id" + (lock ? " FOR SHARE" : ""))
                .param("ids", ids).query(Candidate.class).list();
    }

    List<Model> models() {
        return jdbc.sql("SELECT id,product_id,model_no FROM t_device_model").query(Model.class).list();
    }

    List<Model> models(String number) {
        return jdbc.sql("SELECT id,product_id,model_no FROM t_device_model WHERE model_no=:number")
                .param("number", number).query(Model.class).list();
    }

    List<Model> modelsByIds(List<Long> ids, boolean lock) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("SELECT id,product_id,model_no FROM t_device_model WHERE id IN (:ids) ORDER BY id"
                        + (lock ? " FOR SHARE" : ""))
                .param("ids", ids).query(Model.class).list();
    }

    Long rootDepartment() {
        return jdbc.sql("SELECT id FROM t_department WHERE dept_no='ROOT' AND status='ACTIVE' FOR SHARE")
                .query(Long.class).optional().orElse(null);
    }

    Long projectType(boolean lock) {
        return jdbc.sql("""
                SELECT i.id FROM t_dictionary d JOIN t_dictionary_item i ON i.dictionary_id=d.id
                WHERE d.dict_code='CUSTOMER_TYPE' AND d.status='ACTIVE'
                  AND i.item_code='OA_UNCLASSIFIED' AND i.status='ACTIVE'
                """ + share(lock)).query(Long.class).optional().orElse(null);
    }

    private static String share(boolean lock) {
        return lock ? " FOR SHARE" : "";
    }
}

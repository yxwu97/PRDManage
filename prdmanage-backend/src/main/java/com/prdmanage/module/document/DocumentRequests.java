package com.prdmanage.module.document;

import com.prdmanage.common.BusinessClock;
import java.time.LocalDateTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Repository;

@Repository
class DocumentRequests {

    private static final int RETENTION_DAYS = 30;
    private final JdbcClient jdbc;
    private final BusinessClock clock;

    DocumentRequests(JdbcClient jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    Saved claim(long actor, byte[] requestId, byte[] digest, LocalDateTime now) {
        jdbc.sql("""
                DELETE FROM t_document_request
                WHERE actor_id=:actor AND client_request_id=:request AND create_time<=:expiry
                """).param("actor", actor).param("request", requestId)
                .param("expiry", now.minusDays(RETENTION_DAYS)).update();
        jdbc.sql("""
                INSERT INTO t_document_request(actor_id,client_request_id,request_digest,create_time)
                VALUES (:actor,:request,:digest,:now)
                ON DUPLICATE KEY UPDATE client_request_id=client_request_id
                """).param("actor", actor).param("request", requestId)
                .param("digest", digest).param("now", now).update();
        return jdbc.sql("""
                SELECT request_digest,document_id,version_id FROM t_document_request
                WHERE actor_id=:actor AND client_request_id=:request FOR UPDATE
                """).param("actor", actor).param("request", requestId)
                .query(Saved.class).single();
    }

    void complete(long actor, byte[] requestId, long documentId, long versionId, LocalDateTime now) {
        jdbc.sql("""
                UPDATE t_document_request SET document_id=:document,version_id=:version,create_time=:now
                WHERE actor_id=:actor AND client_request_id=:request
                """).param("actor", actor).param("request", requestId).param("document", documentId)
                .param("version", versionId).param("now", now).update();
    }

    @Scheduled(fixedDelayString = "${prdmanage.documents.request-cleanup-interval:PT1H}",
               initialDelayString = "${prdmanage.documents.request-cleanup-interval:PT1H}")
    public void cleanExpiredRequests() {
        jdbc.sql("""
                DELETE FROM t_document_request WHERE create_time<=:expiry
                ORDER BY create_time,actor_id,client_request_id LIMIT 500
                """).param("expiry", clock.utcDateTime().minusDays(RETENTION_DAYS)).update();
    }

    record Saved(byte[] requestDigest, Long documentId, Long versionId) {
    }
}

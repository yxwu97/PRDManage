package com.prdmanage.module.file;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class LegacyAttachmentCheck {
    private final JdbcClient db;
    private final PrivateFileStorage storage;
    public LegacyAttachmentCheck(JdbcClient db, PrivateFileStorage storage) {
        this.db=db;
        this.storage=storage;
    }

    public String digest() {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            var files = db.sql("""
                    SELECT a.adjustment_id, a.file_id, f.storage_key, f.size_bytes
                    FROM t_performance_adjustment_attachment a
                    LEFT JOIN t_file f ON f.id=a.file_id AND f.state='BOUND'
                    ORDER BY a.adjustment_id,a.file_id
                    """).query((rs,i) -> new Attachment(rs.getLong(1),rs.getLong(2),rs.getBytes(3),rs.getLong(4))).list();
            for (var file : files) {
                if (file.key()==null) throw new IllegalStateException("历史附件绑定失效");
                digest.update((file.adjustment()+":"+file.id()+":"+file.size()+":").getBytes(StandardCharsets.US_ASCII));
                try (var input = new DigestInputStream(storage.read(new String(file.key(),StandardCharsets.US_ASCII)),digest)) {
                    if (input.transferTo(OutputStream.nullOutputStream())!=file.size())
                        throw new IllegalStateException("历史附件长度不符");
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("无法核验旧调整附件",e);
        }
    }

    private record Attachment(long adjustment,long id,byte[] key,long size) {}
}

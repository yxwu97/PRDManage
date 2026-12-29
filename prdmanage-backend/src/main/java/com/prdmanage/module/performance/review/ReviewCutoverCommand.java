package com.prdmanage.module.performance.review;

import com.prdmanage.PrdManageApplication;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.*;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Offline entry point only. No HTTP endpoint can activate a cutover. */
@Component
public class ReviewCutoverCommand {
    private final ReviewArchiveService archive;
    private final ReviewPeriodMapper periods;
    private final JdbcClient db;
    private final TransactionTemplate tx;

    public ReviewCutoverCommand(ReviewArchiveService archive, ReviewPeriodMapper periods,
                                JdbcClient db, TransactionTemplate tx) {
        this.archive=archive;
        this.periods=periods;
        this.db=db;
        this.tx=tx;
    }

    public static void run(String[] args) throws IOException {
        if (args.length!=2 || !Set.of("prepare","stage","activate").contains(args[1]))
            throw new IllegalArgumentException("--review-cutover prepare|stage|activate");
        String step = args[1];
        String month = required("PRD_REVIEW_MONTH","[1-9][0-9]{3}-[0-9]{2}");
        String batch = required("PRD_REVIEW_BATCH","[A-Za-z0-9_-]{1,64}");
        String approval = required("PRD_REVIEW_APPROVAL","[A-Za-z0-9_.:-]{1,96}");
        required("PRD_REVIEW_WRITES_PAUSED","YES");
        String digest = required("PRD_REVIEW_BACKUP_SHA256","[0-9a-f]{64}");
        Path manifest = Path.of(required("PRD_REVIEW_BACKUP_MANIFEST",".+"));
        if (!manifest.isAbsolute() || !Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS)
                || Files.size(manifest)==0 || !sha256(manifest).equals(digest))
            throw new IllegalArgumentException("备份清单不可读或校验值不一致");
        if (step.equals("activate")) required("PRD_REVIEW_RECONCILED","YES");
        LocalDate activation = YearMonth.parse(month).atDay(1);
        try (var context = SpringApplication.run(PrdManageApplication.class,
                "--review-cutover", "--server.port=-1", "--management.server.port=-1", "--prdmanage.files.cleanup-interval=P365D",
                "--prdmanage.documents.request-cleanup-interval=P365D")) {
            context.getBean(ReviewCutoverCommand.class).execute(step,activation,batch,approval,digest);
        }
        System.out.println("旧考核归档阶段完成 " + step + " " + month + " " + batch);
    }

    private static String required(String key, String pattern) {
        String value = System.getenv(key);
        if (value==null || !value.matches(pattern)) throw new IllegalArgumentException("未配置或无效的 " + key);
        return value;
    }

    private static String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var in = new DigestInputStream(Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS),digest)) {
                in.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void execute(String step,LocalDate month,String batch,String approval,String digest) {
        tx.executeWithoutResult(status -> {
            var cut = periods.lockCutover();
            if (cut.active() || !month.equals(cut.activationMonth()))
                throw ReviewErrors.conflict("授权启用月与数据库不符或已切换");
            if (step.equals("prepare")) {
                archive.prepare(month,batch);
                db.sql("""
                        UPDATE t_review_cutover SET check_summary=JSON_SET(check_summary,'$.approval',?,'$.manifest',?)
                        WHERE id=1
                        """).params(approval,digest).update();
                return;
            }
            if (!batch.equals(cut.archiveBatch()) || !db.sql("""
                    SELECT EXISTS(SELECT 1 FROM t_review_cutover WHERE id=1
                        AND BINARY (check_summary->>'$.approval')=BINARY ?
                        AND check_summary->>'$.manifest'=?)
                    """).params(approval,digest).query(Boolean.class).single())
                throw ReviewErrors.conflict("批次、审批或备份清单不符");
            if (step.equals("activate")) archive.activate(batch);
        });
        if (step.equals("stage")) archive.stage(batch);
    }
}

package com.prdmanage.module.file;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class FileSettings {

    static final long MAX_BYTES = 52_428_800;
    final Path root;
    final Duration uploadLease;
    final Duration temporaryRetention;
    final Duration unboundRetention;
    final Duration purgeLease;
    final int cleanupBatchSize;

    FileSettings(@Value("${prdmanage.files.root}") Path root,
                 @Value("${prdmanage.files.upload-lease:PT30M}") Duration uploadLease,
                 @Value("${prdmanage.files.temporary-retention:PT24H}") Duration temporaryRetention,
                 @Value("${prdmanage.files.unbound-retention:P7D}") Duration unboundRetention,
                 @Value("${prdmanage.files.purge-lease:PT5M}") Duration purgeLease,
                 @Value("${prdmanage.files.cleanup-batch-size:50}") int cleanupBatchSize) {
        this.root = root.toAbsolutePath().normalize();
        this.uploadLease = requirePositive(uploadLease);
        this.temporaryRetention = requirePositive(temporaryRetention);
        this.unboundRetention = requirePositive(unboundRetention);
        this.purgeLease = requirePositive(purgeLease);
        if (cleanupBatchSize < 1 || cleanupBatchSize > 1000) {
            throw new IllegalArgumentException("文件清理批量大小须在 1 到 1000 之间");
        }
        this.cleanupBatchSize = cleanupBatchSize;
    }

    private static Duration requirePositive(Duration duration) {
        if (duration.toMillis() < 1) {
            throw new IllegalArgumentException("文件保留期限至少为一毫秒");
        }
        return Duration.ofMillis(duration.toMillis());
    }
}

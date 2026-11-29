package com.prdmanage.module.file;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class FileCleanupScheduler {

    private final FileCleanupService cleanup;

    FileCleanupScheduler(FileCleanupService cleanup) {
        this.cleanup = cleanup;
    }

    @Scheduled(fixedDelayString = "${prdmanage.files.cleanup-interval:PT15M}",
               initialDelayString = "${prdmanage.files.cleanup-interval:PT15M}")
    public void cleanExpiredFiles() {
        cleanup.clean();
    }
}

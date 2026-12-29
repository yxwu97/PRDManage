package com.prdmanage.module.performance.review;

import com.prdmanage.config.BackgroundJob;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.*;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class ReviewRefreshJob implements BackgroundJob,AutoCloseable {
    private final ReviewRefreshService service;
    private final ExecutorService executor=Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon(true).name("monthly-review-refresh").factory());
    private boolean running,pending,closed,recovered;

    public ReviewRefreshJob(ReviewRefreshService service) { this.service=service; }
    @Override public Kind kind() { return Kind.REVIEW; }

    @Override public synchronized void tick() {
        if (closed) return;
        if (running) {
            pending=true;
            return;
        }
        running=true;
        executor.execute(this::run);
    }

    private void run() {
        int followUps=0;
        while (true) {
            boolean again=false;
            try {
                if (!recovered) {
                    service.recover();
                    recovered=true;
                }
                again=service.check();
            } catch(RuntimeException error) {
                recovered=false;
                LoggerFactory.getLogger(ReviewRefreshJob.class).warn("月考刷新未完成，将在下一轮重试 ({})",
                        error.getClass().getSimpleName());
            }
            synchronized (this) {
                // Limit immediate retries on a persistently changing source, but never lose a queued tick.
                if (closed || (!pending && (!again || followUps>=2))) {
                    running=false;
                    return;
                }
                followUps=pending?0:followUps+1;
                pending=false;
            }
        }
    }

    @PreDestroy @Override public void close() {
        synchronized(this) {
            closed=true;
            executor.shutdown();
        }
        try {
            if (!executor.awaitTermination(30,TimeUnit.SECONDS)) executor.shutdownNow();
        } catch(InterruptedException ex) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}

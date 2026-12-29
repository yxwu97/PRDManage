package com.prdmanage.config;

import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.concurrent.*;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public final class BackgroundJobConfiguration implements AutoCloseable {
    private final List<BackgroundJob> jobs;
    private final Environment environment;
    private final ApplicationArguments arguments;
    private ScheduledExecutorService timers;
    public BackgroundJobConfiguration(List<BackgroundJob> jobs, Environment environment, ApplicationArguments arguments) {
        this.jobs=jobs;
        this.environment=environment;
        this.arguments=arguments;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(Ordered.LOWEST_PRECEDENCE)
    public synchronized void start() {
        if (timers!=null || arguments.containsOption("review-cutover") || arguments.containsOption("migrate-only")
                || arguments.containsOption("bootstrap-admin") || "-1".equals(environment.getProperty("server.port"))) return;
        boolean web = environment.getProperty("prdmanage.normal-web",Boolean.class,false);
        for (var job : jobs) {
            String key = job.kind()==BackgroundJob.Kind.OA ? "PRD_OA_SCHEDULER_ENABLED" : "PRD_REVIEW_REFRESH_ENABLED";
            if (!environment.getProperty(key,Boolean.class,web)) continue;
            if (timers==null) timers=Executors.newScheduledThreadPool(jobs.size(),
                Thread.ofPlatform().daemon().name("prd-background-",1).factory());
            timers.scheduleAtFixedRate(()->{
                try { job.tick(); }
                catch (RuntimeException failure) {
                    LoggerFactory.getLogger(BackgroundJobConfiguration.class).error("job={} exception={}",
                            job.kind(),failure.getClass().getSimpleName());
                }
            },0,10,TimeUnit.SECONDS);
        }
    }

    @PreDestroy
    @Override public synchronized void close() {
        if (timers==null) return;
        timers.shutdown();
        try {
            if (!timers.awaitTermination(10,TimeUnit.SECONDS)) timers.shutdownNow();
        } catch (InterruptedException e) {
            timers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}

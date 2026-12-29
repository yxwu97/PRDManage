package com.prdmanage.config;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;

class BackgroundJobConfigurationTest {
    @Test void onlyStartsExplicitlyEnabledJobsAndNeverDuringMaintenance() throws Exception {
        CountDownLatch called = new CountDownLatch(1);
        BackgroundJob job = new BackgroundJob() {
            public Kind kind(){ return Kind.OA; }
            public void tick(){ called.countDown(); }
        };
        var env = new MockEnvironment();
        for (String[] args : List.of(new String[0], new String[]{"--review-cutover"},
                new String[]{"--migrate-only"}, new String[]{"--bootstrap-admin"})) {
            if (args.length > 0) env.setProperty("PRD_OA_SCHEDULER_ENABLED","true");
            try (var config = new BackgroundJobConfiguration(List.of(job),env,new DefaultApplicationArguments(args))) {
                config.start();
                assertFalse(called.await(60,TimeUnit.MILLISECONDS));
            }
        }
        try (var config = new BackgroundJobConfiguration(List.of(job),env,new DefaultApplicationArguments())) {
            config.start();
            assertTrue(called.await(2,TimeUnit.SECONDS));
        }
    }
}

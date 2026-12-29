package com.prdmanage.module.performance;

import com.prdmanage.module.performance.review.ReviewRefreshJob;
import com.prdmanage.module.performance.review.ReviewRefreshService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReviewRefreshJobTest {
    @Test void onlyEnabledWebInstanceDrivesAutomaticReviewAndNeverCollectsOa() throws Exception {
        var service=mock(ReviewRefreshService.class);
        var env=new org.springframework.mock.env.MockEnvironment()
            .withProperty("prdmanage.normal-web","true")
            .withProperty("PRD_REVIEW_REFRESH_ENABLED","true")
            .withProperty("PRD_OA_SCHEDULER_ENABLED","false");
        var oa=mock(com.prdmanage.config.BackgroundJob.class);
        when(oa.kind()).thenReturn(com.prdmanage.config.BackgroundJob.Kind.OA);
        try(var job=new ReviewRefreshJob(service)) {
            for(String option:java.util.List.of("--migrate-only","--bootstrap-admin","--review-cutover","--disabled","--web")) {
                env.setProperty("PRD_REVIEW_REFRESH_ENABLED",String.valueOf(!option.equals("--disabled")));
                try(var timer=new com.prdmanage.config.BackgroundJobConfiguration(java.util.List.of(oa,job),env,
                        new org.springframework.boot.DefaultApplicationArguments(option))) {
                    timer.start();
                    timer.start();
                    if(option.equals("--web")) {
                        verify(service,timeout(5000)).check();
                        verify(service).recover();
                    } else verifyNoInteractions(service);
                }
            }
            verify(oa,never()).tick();
        }
    }

    @Test void coalescesTicksDuringOneReadAndImmediatelyChasesLateChanges() throws InterruptedException {
        var service=mock(ReviewRefreshService.class);
        var started=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var finished=new CountDownLatch(1);
        when(service.check()).thenAnswer(call->{
            started.countDown();
            assertTrue(release.await(5,TimeUnit.SECONDS));
            return false;
        }).thenReturn(true).thenAnswer(call->{
            finished.countDown();
            return false;
        });
        var job=new ReviewRefreshJob(service);
        try (job) {
            job.tick();
            assertTrue(started.await(5,TimeUnit.SECONDS));
            for (int i=0;i<50;i++) job.tick();
            verify(service).check();
            release.countDown();
            assertTrue(finished.await(5,TimeUnit.SECONDS));
        }
        job.tick();
        verify(service).recover();
        verify(service,times(3)).check();
    }

    @Test void noImplicitStartupAndNoRetryStormOnContinuousWrites() throws InterruptedException {
        var service=mock(ReviewRefreshService.class);
        var attempts=new CountDownLatch(3);
        when(service.check()).thenAnswer(call->{ attempts.countDown(); return true; });
        try (var job=new ReviewRefreshJob(service)) {
            verifyNoInteractions(service);
            job.tick();
            assertTrue(attempts.await(5,TimeUnit.SECONDS));
        }
        verify(service,times(3)).check();
    }
}

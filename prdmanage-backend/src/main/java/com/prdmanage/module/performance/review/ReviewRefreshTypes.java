package com.prdmanage.module.performance.review;

import java.time.LocalDate;
import java.time.LocalDateTime;

public final class ReviewRefreshTypes {
    private ReviewRefreshTypes() {}

    public record Live(String state,LocalDate cutoffDate,LocalDateTime checkedAt,LocalDateTime publishedAt,
                       LocalDateTime lastSuccessAt,String reasonCode,String attemptSeq) {}

    public record Status(String serverMonth,String month,String revision,String periodVersion,
                         String accessStamp,String previousAccessStamp,Live live,boolean roleRefreshPending) {}

    public record State(LocalDate month,long attemptSeq,String state,LocalDateTime startedAt,LocalDateTime checkedAt,
                        LocalDateTime publishedAt,Long publishedRevision,LocalDateTime lastSuccessAt,
                        String reasonCode,LocalDateTime retryAt,long roleSeq,long appliedRoleSeq) {}

    record Attempt(LocalDate month,long seq,LocalDateTime start,String prior,String trigger,
                   Long revision,LocalDate cutoff,String rule,long roleSeq) {}
}

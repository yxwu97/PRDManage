package com.prdmanage.module.performance.review;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.performance.LegacyScoreSnapshot;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ReviewArchiveService {
    private final ReviewArchiveMapper mapper;
    private final ReviewPeriodMapper periods;
    private final ReviewArchiveBatchMapper batches;
    private final LegacyScoreSnapshot scores;
    private final TransactionTemplate tx;
    private final BusinessClock clock;
    private final com.prdmanage.module.file.LegacyAttachmentCheck attachments;

    public ReviewArchiveService(ReviewArchiveMapper mapper, ReviewPeriodMapper periods, ReviewArchiveBatchMapper batches,
                                LegacyScoreSnapshot scores, TransactionTemplate tx, BusinessClock clock,
                                com.prdmanage.module.file.LegacyAttachmentCheck attachments) {
        this.attachments=attachments;
        this.mapper=mapper;
        this.periods=periods;
        this.batches=batches;
        this.scores=scores;
        this.tx=tx;
        this.clock=clock;
    }

    @Transactional
    public void prepare(LocalDate month,String batch) {
        var config = periods.lockCutover();
        if (batch==null || !batch.matches("[A-Za-z0-9_-]{1,64}") || month==null || !month.equals(config.activationMonth())
                || month.isAfter(clock.businessDate()) || config.active()) {
            throw ReviewErrors.conflict("核对已确认的启用月及切换批次");
        }
        if (batches.hasAdjustments(month)) throw ReviewErrors.conflict("启用月及以后仍有旧调整，请先对账");
        if ("PREPARING".equals(config.state()) && !batch.equals(config.archiveBatch()))
            throw ReviewErrors.conflict("切换批次不一致");
        batches.prepare(batch,attachments.digest());
        mapper.copy(batch);
        mapper.permissions(batch,month.minusMonths(1),false);
    }

    private LocalDate requireBatch(String batch) {
        var cut = periods.lockCutover();
        if (!"PREPARING".equals(cut.state()) || !cut.archiveBatch().equals(batch))
            throw ReviewErrors.conflict("没有匹配的准备中批次");
        return cut.activationMonth();
    }

    public void stage(String batch) {
        LocalDate stop = tx.execute(status -> {
            LocalDate m = requireBatch(batch);
            mapper.verify(batch);
            return m;
        });
        for (LocalDate day=batches.first(stop.minusMonths(1)); day.isBefore(stop); day=day.plusMonths(1)) {
            LocalDate month = day;
            tx.executeWithoutResult(status -> {
                requireBatch(batch);
                if (batches.complete(batch,month)) return;
                scores.capture(batch,month,mapper.actors(),false);
                batches.checkpoint(batch,month);
            });
        }
    }

    @Transactional
    public void activate(String batch) {
        var m = requireBatch(batch);
        mapper.verify(batch);
        mapper.permissions(batch,m.minusMonths(1),true);
        if (!attachments.digest().equals(batches.attachmentDigest())) throw ReviewErrors.conflict("归档期间附件发生变化");
        var actors = mapper.actors();
        int count=0;
        for (var day=batches.first(m.minusMonths(1));day.isBefore(m);day=day.plusMonths(1)) {
            if (!batches.complete(batch,day)) throw ReviewErrors.conflict("归档月份未完成");
            scores.capture(batch,day,actors,true);
            count++;
        }
        batches.activate(batch,count,actors.size());
    }
}

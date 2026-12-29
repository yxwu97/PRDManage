package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.OaScheduleTypes.*;
import com.prdmanage.common.*;
import com.prdmanage.config.BackgroundJob;
import java.time.*;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class OaScheduleCoordinator implements BackgroundJob {
    private static final Logger LOG=LoggerFactory.getLogger(OaScheduleCoordinator.class);
    private final OaScheduleMapper plans;
    private final OaScheduleRoundMapper rounds;
    private final OaScheduleItemMapper items;
    private final BusinessClock clock;
    private final List<ScheduledFlowAdapter> adapters;
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final boolean scheduled;
    private boolean recovered;

    OaScheduleCoordinator(OaScheduleMapper plans,OaScheduleRoundMapper rounds,OaScheduleItemMapper items,
                          BusinessClock clock,List<ScheduledFlowAdapter> adapters,JdbcClient db,
                          PlatformTransactionManager transactions,
                          @Value("${PRD_OA_SCHEDULER_ENABLED:${prdmanage.normal-web:false}}") boolean scheduled) {
        this.plans=plans;
        this.rounds=rounds;
        this.items=items;
        this.clock=clock;
        this.adapters=adapters;
        this.db=db;
        this.scheduled=scheduled;
        tx=new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    @Override public Kind kind() { return Kind.OA; }

    private record Dispatch(long round,String type,CurrentUser actor,ScheduledFlowAdapter.Starter starter) {}

    private void recover() {
        if (recovered) return;
        tx.executeWithoutResult(status->OaScheduleCompletion.recover(db,clock.utcDateTime()));
        recovered=true;
    }

    @Override public synchronized void tick() {
        recover();
        List<Dispatch> work=tx.execute(status->claim(plans.read(true),clock.utcDateTime()));
        dispatch(work);
    }

    synchronized Plan save(CurrentUser actor,Command command) {
        if (scheduled) tick();
        return tx.execute(status->{
            var old=plans.read(true);
            var now=clock.utcDateTime();
            if (scheduled && old.enabled() && !old.nextDueAt().isAfter(now))
                throw new ApiException(HttpStatus.CONFLICT,"SCHEDULE_DUE","计划正在到点处理，请稍后重新读取");
            var today=now.atOffset(ZoneOffset.UTC).atZoneSameInstant(BusinessClock.BUSINESS_ZONE).toLocalDate();
            var next=command.enabled()?OaScheduleTypes.next(now,command.time(),rounds.claimed(today)):null;
            plans.save(actor,old,command,next,now);
            return plans.read(false);
        });
    }

    // The locking read serializes edits and claims. Read all five stored settings in one MVCC view.
    private List<Dispatch> claim(Plan plan,LocalDateTime now) {
        if (!plan.enabled() || plan.nextDueAt().isAfter(now)) return List.of();
        var work=new ArrayList<Dispatch>();
        var due=plan.nextDueAt();
        for (int i=0;i<31 && !due.isAfter(now);i++,due=due.plusDays(1)) {
            var day=due.atOffset(ZoneOffset.UTC).atZoneSameInstant(BusinessClock.BUSINESS_ZONE).toLocalDate();
            if (rounds.claimed(day)) continue;
            boolean missed=!now.isBefore(due.plusMinutes(1));
            long round=rounds.create(day,due,plan,now,missed);
            CurrentUser actor=missed?null:plans.admin(plan.authorizedBy());
            for (String type:FLOWS) {
                ScheduledFlowAdapter.Prepared snapshot=null;
                String reason=missed?"MISSED":actor==null?"AUTH_REVOKED":null;
                if (reason==null) {
                    try {
                        snapshot=adapters.stream().filter(a->a.accepts(type)).findFirst().orElseThrow().snapshot(type);
                        if (!snapshot.enabled()) reason="DISABLED";
                        else if (snapshot.starter()==null || snapshot.settings().startDate()==null) reason="INVALID_CONFIG";
                    } catch (EmptyResultDataAccessException missing) {
                        reason="NOT_CONFIGURED";
                    }
                }
                items.insert(round,type,snapshot,reason,now);
                if (reason==null) work.add(new Dispatch(round,type,actor,snapshot.starter()));
            }
            if (!missed && work.isEmpty()) OaScheduleRoundMapper.summarize(db,round,now);
        }
        plans.advance(due);
        return work;
    }

    private void dispatch(List<Dispatch> work) {
        // A single bad flow must not stop the four other independent workers.
        for (var task:work) {
            String reason;
            try {
                if (task.starter().start(task.actor(),task.round())) continue;
                reason="BUSY";
            } catch (ScheduledFlowAdapter.Revoked revoked) {
                reason="AUTH_REVOKED";
            } catch (RuntimeException failure) {
                LOG.warn("OA schedule {} {} dispatch failed ({})",task.round(),task.type(),failure.getClass().getSimpleName());
                reason="DISPATCH_FAILED";
            }
            String code=reason;
            try {
                tx.executeWithoutResult(status->items.stop(task.round(),task.type(),code,clock.utcDateTime()));
            } catch (RuntimeException failure) {
                recovered=false;
                LOG.warn("OA schedule {} {} terminal update failed ({})",task.round(),task.type(),failure.getClass().getSimpleName());
            }
        }
    }
}

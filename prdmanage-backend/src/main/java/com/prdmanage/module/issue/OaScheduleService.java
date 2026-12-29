package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.OaScheduleTypes.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class OaScheduleService {
    private final OaScheduleCoordinator coordinator;
    private final OaScheduleMapper plans;
    private final OaScheduleRoundMapper rounds;
    private final OaScheduleItemMapper items;

    OaScheduleService(OaScheduleCoordinator coordinator,OaScheduleMapper plans,
                      OaScheduleRoundMapper rounds,OaScheduleItemMapper items) {
        this.coordinator=coordinator;
        this.plans=plans;
        this.rounds=rounds;
        this.items=items;
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Settings get() {
        return settings(plans.read(false));
    }
    private Settings settings(Plan p) {
        return new Settings(p.enabled(),p.dailyTime()==null?null:p.dailyTime().toString(),
                BusinessClock.BUSINESS_ZONE.getId(),p.nextDueAt(),p.version(),p.updatedAt(),rounds.last(),items.lastSuccesses());
    }

    Settings save(CurrentUser actor,JsonNode input) {
        return settings(coordinator.save(actor,parse(input)));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PageResult<Round> rounds(int page,int size) { return rounds.list(page,size); }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Detail detail(long id) { return new Detail(rounds.get(id),items.list(id)); }
}

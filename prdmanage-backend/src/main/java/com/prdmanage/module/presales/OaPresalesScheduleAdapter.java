package com.prdmanage.module.presales;

import com.prdmanage.common.ApiException;
import com.prdmanage.module.issue.ScheduledFlowAdapter;
import org.springframework.stereotype.Component;

@Component
class OaPresalesScheduleAdapter implements ScheduledFlowAdapter {
    private final OaPresalesSettingsService settings;
    private final OaPresalesSyncRunService runs;

    OaPresalesScheduleAdapter(OaPresalesSettingsService settings,OaPresalesSyncRunService runs) {
        this.settings=settings;
        this.runs=runs;
    }

    @Override public boolean accepts(String flow) { return !"BSCM04".equals(flow); }

    @Override public Prepared snapshot(String type) {
        var flow=PresalesTypes.Workflow.valueOf(type);
        var config=settings.get(flow);
        Starter start=null;
        if (config.enabled()) {
            try {
                settings.validate(config);
                start=(actor,round)->!runs.startScheduled(actor,flow,round,config).reused();
            } catch (ApiException invalid) {
                // Do not fall back to a full sync or use a different date.
            }
        }
        return new Prepared(config.enabled(),config.version(),config,start);
    }
}

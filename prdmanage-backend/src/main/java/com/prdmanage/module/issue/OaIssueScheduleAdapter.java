package com.prdmanage.module.issue;

import com.prdmanage.common.ApiException;
import org.springframework.stereotype.Component;

@Component
class OaIssueScheduleAdapter implements ScheduledFlowAdapter {
    private final OaSyncSettingsService settings;
    private final OaSyncRunService runs;
    OaIssueScheduleAdapter(OaSyncSettingsService settings,OaSyncRunService runs) {
        this.settings=settings;
        this.runs=runs;
    }
    @Override public boolean accepts(String flow) { return "BSCM04".equals(flow); }

    @Override public Prepared snapshot(String type) {
        var config=settings.get();
        Starter start=null;
        if (config.enabled()) {
            try {
                settings.validate(config);
                start=(actor,round)->!runs.startScheduled(actor,round,config).reused();
            } catch (ApiException invalid) {
                // Preserve the date and version only. An invalid configuration must not launch.
            }
        }
        return new Prepared(config.enabled(),config.version(),config,start);
    }
}

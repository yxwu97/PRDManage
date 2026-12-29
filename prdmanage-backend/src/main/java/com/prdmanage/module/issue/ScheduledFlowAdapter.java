package com.prdmanage.module.issue;

import com.prdmanage.common.CurrentUser;

public interface ScheduledFlowAdapter {
    boolean accepts(String type);
    Prepared snapshot(String type);

    @FunctionalInterface
    interface Starter {
        /** False when a manual or scheduled batch already owns the slot. */
        boolean start(CurrentUser actor,long round);
    }

    record Prepared(boolean enabled,long version,OaWorkflowClient.Settings settings,Starter starter) {}

    final class Revoked extends RuntimeException {}
}

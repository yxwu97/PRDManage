package com.prdmanage.module.presales;

import java.util.List;

interface PresalesSourceHook {
    void afterManualChange(PresalesMapper.Stored after, List<Long> afterOwners, boolean ownersTouched, boolean adminReopened);
}

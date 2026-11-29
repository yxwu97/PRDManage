package com.prdmanage.module.auth;

import com.prdmanage.common.CurrentUser;

record Account(long id, String userNo, String displayName, boolean systemAdmin,
               String status, String passwordHash, long sessionEpoch) {

    boolean active() {
        return "ACTIVE".equals(status);
    }

    CurrentUser currentUser() {
        return new CurrentUser(id, userNo, displayName, systemAdmin);
    }
}

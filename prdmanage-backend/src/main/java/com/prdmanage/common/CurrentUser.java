package com.prdmanage.common;

public record CurrentUser(long id, String userNo, String displayName, boolean systemAdmin) {
}

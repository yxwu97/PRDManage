package com.prdmanage.module.performance.review;

import com.prdmanage.common.ApiException;
import org.springframework.http.HttpStatus;

final class ReviewErrors {
    private ReviewErrors() {}
    static ApiException invalid(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REVIEW_INVALID", message);
    }
    static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, "REVIEW_CONFLICT", message);
    }
    static ApiException monthOpen() {
        return new ApiException(HttpStatus.CONFLICT,"REVIEW_MONTH_OPEN","考核月结束后，次月起可办理评定、反馈、本人确认和批准");
    }
    static ApiException recalculate(String reason) {
        return conflict(reason+"，请先复核并按月核算。无核算权限时，请联系有核算权限的人员");
    }
    static ApiException historyChanged(String reason) {
        return conflict(reason+"，请联系有核算权限的人员核对影响范围，历史回算须另行授权");
    }
    static ApiException denied() {
        return new ApiException(HttpStatus.FORBIDDEN, "REVIEW_DENIED", "无此月表操作权限");
    }
    static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "REVIEW_NOT_FOUND", "月表或人员不存在");
    }
}

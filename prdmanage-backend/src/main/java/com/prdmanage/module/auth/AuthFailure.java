package com.prdmanage.module.auth;

import com.prdmanage.common.ApiException;
import org.springframework.http.HttpStatus;

final class AuthFailure {

    private AuthFailure() {
    }

    static ApiException loginRejected() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "账号或密码无效");
    }

    static ApiException sessionExpired() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_EXPIRED", "会话已失效，请重新登录");
    }

    static ApiException sessionStoreUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "SESSION_STORE_UNAVAILABLE", "会话服务暂不可用，请稍后重试");
    }
}

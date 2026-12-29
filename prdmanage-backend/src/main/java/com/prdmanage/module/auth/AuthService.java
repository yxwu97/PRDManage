package com.prdmanage.module.auth;

import com.prdmanage.common.ApiErrors;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.SecurityAuditEvents;
import com.prdmanage.module.system.permission.PermissionService;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class AuthService {
    private static final Logger LOG = LoggerFactory.getLogger(AuthService.class);

    private final com.prdmanage.module.performance.review.ReviewPeriodMapper periods;
    private final com.prdmanage.module.performance.review.ReviewAccessPolicy reviewPolicy;
    private final AccountMapper accounts;
    private final JwtSessions sessions;
    private final PasswordPolicy passwords;
    private final AuthRateLimiter limiter;
    private final AccountCredentialsService credentials;
    private final PermissionService permissions;
    private final SecurityAuditEvents audit;

    AuthService(AccountMapper accounts, JwtSessions sessions, PasswordPolicy passwords, AuthRateLimiter limiter,
                AccountCredentialsService credentials, PermissionService permissions, SecurityAuditEvents audit,
                com.prdmanage.module.performance.review.ReviewPeriodMapper periods,
                com.prdmanage.module.performance.review.ReviewAccessPolicy reviewPolicy) {
        this.periods = periods;
        this.reviewPolicy = reviewPolicy;
        this.accounts = accounts;
        this.sessions = sessions;
        this.passwords = passwords;
        this.limiter = limiter;
        this.credentials = credentials;
        this.permissions = permissions;
        this.audit = audit;
    }

    public SessionAuthenticationFilter filter(ApiErrors errors) {
        return new SessionAuthenticationFilter(sessions, accounts, errors);
    }

    AuthDtos.Session login(AuthDtos.Login request, String ip) {
        String userNo = request.userNo().strip().toLowerCase(Locale.ROOT);
        limiter.login(userNo, ip);
        Account account = accounts.findByNumber(userNo).orElse(null);
        if (!passwords.matches(request.password(), account == null ? null : account.passwordHash())
                || account == null || !account.active()) {
            throw AuthFailure.loginRejected();
        }
        var user = authenticatedUser(account.currentUser());
        var session = sessions.open(account);
        auditLogin(account.id(), session);
        return new AuthDtos.Session(session.token(), session.expiresAt(), user);
    }

    private void auditLogin(long actor, JwtSessions.OpenedSession session) {
        try {
            audit.login(actor);
        } catch (RuntimeException failure) {
            logFailure("LOGIN", failure);
            try {
                sessions.close("Bearer " + session.token());
            } catch (RuntimeException revokeFailure) {
                logFailure("LOGIN_REVOCATION", revokeFailure);
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "RETRYABLE_TRANSACTION_ERROR",
                    "操作暂时无法完成，请稍后重试");
        }
    }

    AuthDtos.AuthenticatedUser authenticatedUser(CurrentUser user) {
        var grants = permissions.effectiveSnapshot(user.id(), user.systemAdmin());
        var cut = periods.cutover();
        return new AuthDtos.AuthenticatedUser(user.id(), user.userNo(), user.displayName(), user.systemAdmin(),
                grants.roleCodes(), grants.menus(), grants.permissions(), reviewPolicy.enabled(user, cut),
                reviewPolicy.monthlyAdjustmentEntry(user),
                cut.active() ? java.time.YearMonth.from(cut.activationMonth()).minusMonths(1).toString() : null);
    }

    void changePassword(long userId, long epoch, AuthDtos.ChangePassword request) {
        limiter.changePassword(userId);
        credentials.changePassword(userId, epoch, request.currentPassword(), request.newPassword());
    }

    void logout(String authorization) {
        Long revokedUser = sessions.close(authorization);
        if (revokedUser == null) return;
        try {
            audit.logout(revokedUser);
        } catch (RuntimeException failure) {
            logFailure("LOGOUT", failure);
        }
    }

    private static void logFailure(String action, RuntimeException failure) {
        LOG.error("requestId={} authAuditAction={} exception={}", MDC.get("requestId"), action,
                failure.getClass().getSimpleName());
    }
}

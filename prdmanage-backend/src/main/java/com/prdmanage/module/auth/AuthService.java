package com.prdmanage.module.auth;

import com.prdmanage.common.ApiErrors;
import java.util.Locale;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final AccountMapper accounts;
    private final JwtSessions sessions;
    private final PasswordPolicy passwords;
    private final AuthRateLimiter limiter;
    private final AccountCredentialsService credentials;

    AuthService(AccountMapper accounts, JwtSessions sessions, PasswordPolicy passwords, AuthRateLimiter limiter,
                AccountCredentialsService credentials) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.passwords = passwords;
        this.limiter = limiter;
        this.credentials = credentials;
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
        return sessions.open(account);
    }

    void changePassword(long userId, long epoch, AuthDtos.ChangePassword request) {
        limiter.changePassword(userId);
        credentials.changePassword(userId, epoch, request.currentPassword(), request.newPassword());
    }

    void logout(String authorization) {
        sessions.close(authorization);
    }
}

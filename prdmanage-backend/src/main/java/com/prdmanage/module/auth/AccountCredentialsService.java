package com.prdmanage.module.auth;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.system.OperationAudit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AccountCredentialsService {

    private final AccountMapper accounts;
    private final PasswordPolicy passwords;
    private final BusinessClock clock;
    private final OperationAudit audit;

    AccountCredentialsService(AccountMapper accounts, PasswordPolicy passwords, BusinessClock clock,
                              OperationAudit audit) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.clock = clock;
        this.audit = audit;
    }

    @Transactional
    public void changePassword(long userId, long expectedEpoch, String currentPassword, String newPassword) {
        var account = accounts.lock(userId).orElseThrow(AuthFailure::sessionExpired);
        if (!account.active() || account.sessionEpoch() != expectedEpoch) {
            throw AuthFailure.sessionExpired();
        }
        if (!passwords.matches(currentPassword, account.passwordHash())) {
            throw AuthFailure.loginRejected();
        }
        accounts.changePassword(userId, passwords.hash(newPassword, "newPassword"), clock.utcDateTime());
        audit.record(userId, "USER", userId, "CHANGE_PASSWORD");
    }
}

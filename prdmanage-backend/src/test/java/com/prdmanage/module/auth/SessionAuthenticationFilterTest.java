package com.prdmanage.module.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiErrors;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.RedisKeys;
import com.prdmanage.common.CurrentUser;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;

class SessionAuthenticationFilterTest {

    private final JwtSessions sessions = new JwtSessions(null, new RedisKeys("test:"), new BusinessClock(),
            "", Duration.ofHours(1)) {
        @Override
        SessionClaims verify(String token) {
            return new SessionClaims(42L, 3L, "test-id");
        }
    };
    private Account databaseAccount;
    private final AccountMapper accounts = new AccountMapper(null) {
        @Override
        Optional<Account> findById(long id) {
            return Optional.ofNullable(databaseAccount).filter(account -> id == account.id());
        }
    };
    private final SessionAuthenticationFilter filter =
            new SessionAuthenticationFilter(sessions, accounts, new ApiErrors(new ObjectMapper()));

    @AfterEach
    void resetSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void exposesCurrentDatabaseIdentityAndAuthority() throws Exception {
        databaseAccount = new Account(42L, "ADMIN", "管理员", true, "ACTIVE", null, 3L);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request(), response, chain);

        var authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication.getPrincipal()).isEqualTo(new CurrentUser(42L, "ADMIN", "管理员", true));
        assertThat(authentication.getDetails()).isEqualTo(3L);
        assertThat(authentication.getAuthorities()).extracting("authority").containsExactly("ROLE_SYSTEM_ADMIN");
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void rejectsDisabledAccountAndStaleEpoch() throws Exception {
        for (var account : List.of(
                new Account(42L, "A", "A", false, "DISABLED", null, 3L),
                new Account(42L, "A", "A", false, "ACTIVE", null, 4L))) {
            databaseAccount = account;
            var response = new MockHttpServletResponse();
            var chain = new MockFilterChain();

            filter.doFilter(request(), response, chain);

            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getContentAsString()).contains("SESSION_EXPIRED");
            assertThat(chain.getRequest()).isNull();
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        }
    }

    @Test
    void loginBypassesStaleSessionButRemovedActivationDoesNot() throws Exception {
        var login = new MockFilterChain();
        filter.doFilter(request("POST", "/api/auth/login"), new MockHttpServletResponse(), login);
        assertThat(login.getRequest()).isNotNull();

        var activation = new MockFilterChain();
        var response = new MockHttpServletResponse();
        filter.doFilter(request("POST", "/api/auth/activate"), response, activation);
        assertThat(activation.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("SESSION_EXPIRED");
    }

    private MockHttpServletRequest request() {
        return request("GET", "/api/auth/me");
    }

    private MockHttpServletRequest request(String method, String path) {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.addHeader("Authorization", "Bearer test");
        return request;
    }
}

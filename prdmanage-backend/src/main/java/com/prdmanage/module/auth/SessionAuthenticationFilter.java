package com.prdmanage.module.auth;

import com.prdmanage.common.ApiErrors;
import com.prdmanage.common.ApiException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class SessionAuthenticationFilter extends OncePerRequestFilter {

    private final JwtSessions sessions;
    private final AccountMapper accounts;
    private final ApiErrors errors;

    SessionAuthenticationFilter(JwtSessions sessions, AccountMapper accounts, ApiErrors errors) {
        this.sessions = sessions;
        this.accounts = accounts;
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return path.startsWith("/actuator/health") ||
                ("POST".equals(request.getMethod()) && (path.equals("/api/auth/login")
                        || path.equals("/api/auth/logout")));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = JwtSessions.bearer(request.getHeader(HttpHeaders.AUTHORIZATION));
        if (token != null) {
            try {
                setAuthentication(token);
            } catch (ApiException failure) {
                errors.write(request, response, failure);
                return;
            } catch (DataAccessException failure) {
                errors.write(request, response, new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "RETRYABLE_TRANSACTION_ERROR", "账号服务暂不可用，请稍后重试"));
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private void setAuthentication(String token) {
        var claims = sessions.verify(token);
        var account = accounts.findById(claims.userId()).orElseThrow(AuthFailure::sessionExpired);
        if (!account.active() || account.sessionEpoch() != claims.epoch()) {
            throw AuthFailure.sessionExpired();
        }
        var authorities = account.systemAdmin() ? List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN")) :
                List.<SimpleGrantedAuthority>of();
        var authentication = UsernamePasswordAuthenticationToken.authenticated(account.currentUser(), null, authorities);
        authentication.setDetails(claims.epoch());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}

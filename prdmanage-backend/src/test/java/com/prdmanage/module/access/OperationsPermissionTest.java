package com.prdmanage.module.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.permission.PermissionService;
import jakarta.servlet.DispatcherType;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerMapping;

class OperationsPermissionTest {
    private final PermissionService permissions = mock(PermissionService.class);
    private final ModulePermissionInterceptor guard = new ModulePermissionInterceptor(permissions);
    private final CurrentUser user = new CurrentUser(1L, "ops", "ops", false);

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void requiresBothViewsAndTheRequestedIssueAction() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        for (int bits = 0; bits < 16; bits++) {
            boolean canView = (bits & 3) == 3;
            boolean canEdit = canView && (bits & 4) != 0;
            when(permissions.hasAction(user, "PRESALES_SUPPORT", "VIEW")).thenReturn((bits & 1) != 0);
            when(permissions.hasAction(user, "ISSUE", "VIEW")).thenReturn((bits & 2) != 0);
            when(permissions.hasAction(user, "ISSUE", "EDIT")).thenReturn((bits & 4) != 0);
            when(permissions.hasAction(user, "ISSUE", "EXPORT")).thenReturn((bits & 8) != 0);
            check("GET", "", canView);
            check("GET", "/{id}/oa-source", canView);
            check("POST", "/{id}", canEdit);
            check("PATCH", "/{id}/priority", canEdit);
            check("POST", "/{id}/transitions", canEdit);
            check("POST", "/{id}/oa-source/acknowledge", canEdit);
            check("POST", "/batch-status", canEdit);
            check("POST", "/exports", canView && (bits & 8) != 0);
        }
    }

    @Test
    void onlyResumesTheSameAuthorizedStreamingExport() {
        Object resolved = this;
        String route = "/api/technical-support/operations/exports";
        var request = new MockHttpServletRequest("POST", route);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, route);
        var response = new MockHttpServletResponse();
        request.setDispatcherType(DispatcherType.ASYNC);
        assertThatThrownBy(() -> guard.preHandle(request, response, resolved)).isInstanceOf(ApiException.class);
        request.setDispatcherType(DispatcherType.REQUEST);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
        when(permissions.hasAction(user, "PRESALES_SUPPORT", "VIEW")).thenReturn(true);
        when(permissions.hasAction(user, "ISSUE", "VIEW")).thenReturn(true);
        when(permissions.hasAction(user, "ISSUE", "EXPORT")).thenReturn(true);
        assertThat(guard.preHandle(request, response, resolved)).isTrue();
        SecurityContextHolder.clearContext();
        request.setDispatcherType(DispatcherType.ASYNC);
        assertThat(guard.preHandle(request, response, resolved)).isTrue();
        request.setDispatcherType(DispatcherType.REQUEST);
        assertThatThrownBy(() -> guard.preHandle(request, response, resolved)).isInstanceOf(ApiException.class);
    }

    private static Class<?> operationsController() {
        try { return Class.forName("com.prdmanage.module.issue.OperationsSupportController"); }
        catch (ClassNotFoundException e) { throw new AssertionError(e); }
    }

    private void check(String method, String suffix, boolean allow) {
        String route = "/api/technical-support/operations" + suffix;
        var request = new MockHttpServletRequest(method, route);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, route);
        var response = new MockHttpServletResponse();
        Object handler = this;
        if (suffix.equals("/{id}")) {
            var methodInfo = java.util.Arrays.stream(operationsController().getDeclaredMethods())
                    .filter(m -> m.isAnnotationPresent(UpdateAction.class)).findFirst().orElseThrow();
            handler = new org.springframework.web.method.HandlerMethod(mock(methodInfo.getDeclaringClass()), methodInfo);
        }
        Object resolved = handler;
        if (allow) {
            assertThat(guard.preHandle(request, response, resolved)).isTrue();
        } else {
            assertThatThrownBy(() -> guard.preHandle(request, response, resolved))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.FORBIDDEN));
        }
    }
}

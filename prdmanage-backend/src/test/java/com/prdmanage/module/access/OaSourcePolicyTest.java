package com.prdmanage.module.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

class OaSourcePolicyTest {
    private final ObjectAccessService access = mock(ObjectAccessService.class);
    private final CurrentUser user = new CurrentUser(42L, "tester", "tester", false);

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void originalIssueAndOperationsUseTheSameImmutableSourceEvenForAnAdministrator(boolean admin) {
        var actor = new CurrentUser(42L, "tester", "tester", admin);
        checkReadOnly(() -> OaSourcePolicy.requireLockedIssue(access, actor, 18, 7, 7, true));
        assertThatCode(() -> OaSourcePolicy.requireLockedIssue(access, actor, 18, 7, 7, false))
                .doesNotThrowAnyException();
    }

    @Test
    void lossOfReadPermissionTakesPrecedenceOverSourceAndStaleVersion() {
        var hidden = new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "不可见");
        when(access.requireReadable(user, new ObjectKey(TargetType.ISSUE, 18))).thenThrow(hidden);
        assertThatThrownBy(() -> OaSourcePolicy.requireLockedIssue(access, user, 18, 6, 7, true)).isSameAs(hidden);
    }

    @Test
    void manualIssueMustStillPassOptimisticConcurrencyCheck() {
        assertThatThrownBy(() -> OaSourcePolicy.requireLockedIssue(access, user, 18, 6, 7, false))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.errorCode()).isEqualTo("VERSION_CONFLICT"));
    }

    @Test
    void supportForeignKeyWinsOverForgedWorkflowOrBrokenMapping() {
        var jdbc = mock(JdbcClient.class, Answers.RETURNS_DEEP_STUBS);
        when(jdbc.sql(org.mockito.ArgumentMatchers.contains("t_presales_oa_source")).param(18L).query(Integer.class).single()).thenReturn(0, 1, 2);
        assertThatCode(() -> OaSourcePolicy.requireSupportWritable(jdbc, 18)).doesNotThrowAnyException();
        checkReadOnly(() -> OaSourcePolicy.requireSupportWritable(jdbc, 18));
        checkReadOnly(() -> OaSourcePolicy.requireSupportWritable(jdbc, 18));
    }

    private static void checkReadOnly(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(e.errorCode()).isEqualTo("OA_SOURCE_READ_ONLY");
            assertThat(e.details()).isEmpty();
        });
    }
}

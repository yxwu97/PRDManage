package com.prdmanage.module.system.role;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.role.RoleTypes.Role;
import com.prdmanage.module.system.role.RoleTypes.RoleMembers;
import com.prdmanage.module.system.role.RoleTypes.RoleWrite;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;

class RoleServiceTest {
    private final RoleMapper mapper = mock(RoleMapper.class, withSettings().mockMaker(MockMakers.SUBCLASS));
    private final OperationAudit audit = mock(OperationAudit.class, withSettings().mockMaker(MockMakers.SUBCLASS));
    private final RoleService service = new RoleService(mapper, new BusinessClock(), audit);

    @Test
    void protectsBuiltinStatusDeletionAndCode() {
        var role = role("RD_ENGINEER", "BUILTIN", "ACTIVE", 1);
        when(mapper.get(7L, true)).thenReturn(Optional.of(role));
        assertError(() -> service.update(7, write("RENAMED", 1L), 5), "OPERATION_FORBIDDEN");
        assertError(() -> service.setActive(7, 1L, false, 5), "OPERATION_FORBIDDEN");
        assertError(() -> service.delete(7, 1, 5), "OPERATION_FORBIDDEN");
    }

    @Test
    void customRoleCodesAreNormalizedAndReferencedRolesCannotBeDeleted() {
        var change = write(" qa_member ", null);
        var role = role("QA_MEMBER", "CUSTOM", "ACTIVE", 0);
        when(mapper.insert(eq("QA_MEMBER"), eq(change), any())).thenReturn(7L);
        when(mapper.get(7, false)).thenReturn(Optional.of(role));
        when(mapper.get(7, true)).thenReturn(Optional.of(role));
        assertThat(service.create(change, 5)).isEqualTo(role);
        service.update(7, write("qa_member", 0L), 5);
        verify(mapper).update(eq(7L), eq("QA_MEMBER"), eq(write("qa_member", 0L)), any());
        when(mapper.assigned(7)).thenReturn(true, false);
        assertError(() -> service.delete(7, 0, 5), "DEPENDENCY_EXISTS");
        service.delete(7, 0, 5);
        verify(mapper).delete(7L);
    }

    @Test
    void administratorRoleOnlyAcceptsDirectUsersAndAuditsChanges() {
        var role = role("SYS_ADMIN", "BUILTIN", "ACTIVE", 1);
        when(mapper.get(7, true)).thenReturn(Optional.of(role));
        assertError(() -> service.saveMembers(7, new RoleMembers(1L, List.of(8L), List.of()), 5), "VALIDATION_FAILED");
        assertError(() -> service.saveMembers(7, new RoleMembers(0L, List.of(), List.of()), 5), "VERSION_CONFLICT");
        when(mapper.members(role)).thenReturn(new RoleMembers(1L, List.of(), List.of(10L)));
        when(mapper.lockUsers(Set.of(10L, 11L))).thenReturn(List.of(11L));
        assertThat(service.saveMembers(7, new RoleMembers(1L, List.of(), List.of(11L)), 5))
                .isEqualTo(new RoleMembers(2L, List.of(), List.of(11L)));
        verify(mapper).saveUsers(eq(role), eq(Set.of(11L)), eq(Set.of(10L)), any());
        verify(audit).record(5L, "USER", 10L, "UPDATE_USER_ROLES");
        verify(audit).record(5L, "USER", 11L, "UPDATE_USER_ROLES");
    }

    private static Role role(String code, String source, String status, long version) {
        return new Role(7, code, code, source, null, 0, status, version, null, null, 0, 0);
    }

    private static RoleWrite write(String code, Long version) {
        return new RoleWrite(code, "测试角色", null, 0, version);
    }

    private static void assertError(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.errorCode()).isEqualTo(code));
    }
}

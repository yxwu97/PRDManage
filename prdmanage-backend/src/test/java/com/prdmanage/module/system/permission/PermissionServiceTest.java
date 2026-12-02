package com.prdmanage.module.system.permission;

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
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.permission.PermissionMapper.Grant;
import com.prdmanage.module.system.permission.PermissionService.MatrixRow;
import com.prdmanage.module.system.permission.PermissionService.ModuleWrite;
import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;

class PermissionServiceTest {
    private final PermissionMapper mapper = mock(PermissionMapper.class, withSettings().mockMaker(MockMakers.SUBCLASS));
    private final PermissionService service = new PermissionService(mapper, new BusinessClock(), mock(OperationAudit.class, withSettings().mockMaker(MockMakers.SUBCLASS)));

    @Test
    void unionsMenusAndActionsAndUsesOnlyViewRolesForScope() {
        when(mapper.effectiveGrants(10L, false)).thenReturn(List.of(
                new Grant(21, "DIRECT", "直接", "CUSTOM", "ACTIVE", "ISSUE", "ACTION", "EDIT", "ALL"),
                new Grant(21, "DIRECT", "直接", "CUSTOM", "ACTIVE", "ISSUE", "MENU", "VISIBLE", "ALL"),
                new Grant(22, "DEPARTMENT", "部门", "CUSTOM", "ACTIVE", "ISSUE", "ACTION", "VIEW", "DEPT_ONLY"),
                new Grant(23, "SELF_READER", "个人", "CUSTOM", "ACTIVE", "ISSUE", "ACTION", "VIEW", "SELF")));
        var snapshot = service.effectiveSnapshot(10, false);
        assertThat(snapshot.roleCodes()).containsExactly("DIRECT", "DEPARTMENT", "SELF_READER");
        assertThat(snapshot.menus()).containsExactly("ISSUE");
        assertThat(snapshot.permissions().get("ISSUE")).containsExactly("VIEW", "EDIT");
        assertThat(service.effectiveMatrix(10, false)).filteredOn(row -> row.moduleCode().equals("ISSUE")).singleElement()
                .satisfies(row -> {
                    assertThat(row.scopeCode()).isEqualTo("DEPT_ONLY");
                    assertThat(row.sourceRoles()).extracting(RoleOption::roleCode)
                            .containsExactly("DIRECT", "DEPARTMENT", "SELF_READER");
                });
    }

    @Test
    void onlyUsesWhitelistedScopesAndReturnsNoScopeWithoutView() {
        var actor = new CurrentUser(10, "reader", "查看人员", false);
        when(mapper.scopeOptions(10L, "ISSUE")).thenReturn(List.of())
                .thenReturn(List.of("SELF", "DEPT_AND_SUB", "ALL"));
        assertThat(service.effectiveScope(actor, "ISSUE")).isNull();
        assertThat(service.effectiveScope(actor, "ISSUE")).isEqualTo("ALL");
        when(mapper.departmentIds(10L, true)).thenReturn(List.of(3L, 9L));
        assertThat(service.accessibleDepartmentIds(10L, "DEPT_AND_SUB")).containsExactly(3L, 9L);
    }

    @Test
    void validatesViewScopeAndModuleActionsAndKeepsAdministratorMatrixReadOnly() {
        when(mapper.role(20L, true)).thenReturn(Optional.of(new RoleOption(20L, "TESTER", "测试员", "CUSTOM", "ACTIVE")));
        when(mapper.role(21L, true)).thenReturn(Optional.of(new RoleOption(21L, "SYS_ADMIN", "管理员", "BUILTIN", "ACTIVE")));
        assertError(() -> service.save(20, "ISSUE", new ModuleWrite(true, List.of("VIEW"), null), 9), "VALIDATION_FAILED");
        assertError(() -> service.save(20, "ISSUE", new ModuleWrite(true, List.of("EDIT"), "SELF"), 9), "VALIDATION_FAILED");
        assertError(() -> service.save(20, "ISSUE", new ModuleWrite(true, List.of("DELETE"), null), 9), "VALIDATION_FAILED");
        assertError(() -> service.save(21, "ISSUE", new ModuleWrite(true, List.of("VIEW"), "ALL"), 9), "OPERATION_FORBIDDEN");
        when(mapper.grants(List.of(20L), "COCKPIT")).thenReturn(List.of()).thenReturn(List.of(
                new Grant(20, "TESTER", "测试员", "CUSTOM", "ACTIVE", "COCKPIT", "ACTION", "VIEW", "NOT_APPLICABLE")));
        var saved = service.save(20, "COCKPIT", new ModuleWrite(false, List.of("VIEW"), null), 9);
        assertThat(saved.actions()).containsExactly("VIEW");
        assertThat(saved.scopeCode()).isEqualTo("NOT_APPLICABLE");
        verify(mapper).save(eq(20L), eq("COCKPIT"), eq(false), eq(List.of("VIEW")), eq("NOT_APPLICABLE"), any());
    }

    @Test
    void administratorSnapshotContainsAllAvailableActions() {
        when(mapper.effectiveGrants(10L, true)).thenReturn(List.of());
        var rows = service.effectiveMatrix(10L, true);
        assertThat(rows).hasSize(14).allMatch(MatrixRow::menuVisible);
        assertThat(service.effectiveSnapshot(10L, true).permissions().get("INTEGRATION_PROJECT"))
                .containsExactly("VIEW", "CREATE", "EDIT", "DELETE", "EXPORT");
    }

    private static void assertError(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.errorCode()).isEqualTo(code));
    }
}

package com.prdmanage.module.system;

import static org.assertj.core.api.Assertions.assertThat;

import com.prdmanage.module.access.ModulePermissionInterceptor;
import com.prdmanage.module.export.ExportResource;
import com.prdmanage.module.system.permission.PermissionCatalog;
import com.prdmanage.module.system.permission.PermissionCatalog.Module;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class RoleAndPermissionUnitTest {

    @Test
    void definesFifteenDistinctBusinessModulesAndSharedProductPermission() {
        assertThat(PermissionCatalog.modules()).hasSize(15).extracting(Module::code).doesNotHaveDuplicates();
        assertThat(PermissionCatalog.find("HARDWARE_PRODUCT")).isEqualTo(PermissionCatalog.find("PRODUCT"));
        assertThat(PermissionCatalog.find("SOFTWARE_PRODUCT")).isEqualTo(PermissionCatalog.find("PRODUCT"));
        assertThat(PermissionCatalog.find("ISSUE").scopes())
                .containsExactly("ALL", "DEPT_AND_SUB", "DEPT_ONLY", "PARTICIPATED", "SELF");
        assertThat(PermissionCatalog.find("PERFORMANCE").actions()).containsExactly("VIEW", "EXPORT");
        var adjustment = PermissionCatalog.find("PERFORMANCE_ADJUSTMENT");
        assertThat(adjustment.actions()).containsExactly("VIEW", "CREATE", "EDIT", "DELETE");
        assertThat(adjustment.scopes()).containsExactly("ALL", "DEPT_AND_SUB", "DEPT_ONLY", "SELF");
        assertThat(PermissionCatalog.find("RD_TASK").actions()).containsExactly("VIEW", "CREATE", "EDIT", "DELETE", "EXPORT");
        assertThat(PermissionCatalog.find("COCKPIT").scopes()).containsExactly("NOT_APPLICABLE");
    }

    @Test
    void mapsPerformanceAdjustmentRoutesToTheirOwnModule() {
        var interceptor = ModulePermissionInterceptor.class;
        for (String route : new String[] {"/api/performance-adjustments", "/api/performance-adjustments/{id}",
                "/api/performance-adjustments/business-options"}) {
            assertThat(ReflectionTestUtils.<String>invokeMethod(interceptor, "module", route))
                    .isEqualTo("PERFORMANCE_ADJUSTMENT");
        }
    }

    @Test
    void mapsHistoricalIssueDatesToIssueViewAndEditPermissions() {
        var interceptor = ModulePermissionInterceptor.class;
        String route = "/api/issues/historical-dates";
        assertThat(ReflectionTestUtils.<String>invokeMethod(interceptor, "module", route)).isEqualTo("ISSUE");
        assertThat(ReflectionTestUtils.<String>invokeMethod(interceptor, "action", route, "POST", false)).isEqualTo("EDIT");
        assertThat(ReflectionTestUtils.<String>invokeMethod(interceptor, "action", route + "/candidates", "GET", false))
                .isEqualTo("VIEW");
    }

    @Test
    void handlesTaskPackageGanttAndBatchDeletePermissions() {
        var interceptor = ModulePermissionInterceptor.class;
        String gantt = "/api/rd-projects/{projectId}/gantt";
        String batchDelete = "/api/tasks/batch-delete";
        assertThat(ReflectionTestUtils.<String>invokeMethod(interceptor, "module", gantt)).isEqualTo("RD_TASK");
        assertThat(ReflectionTestUtils.<String>invokeMethod(interceptor, "action", gantt, "GET", false)).isEqualTo("VIEW");
        assertThat(ReflectionTestUtils.<String>invokeMethod(interceptor, "module", "/api/task-packages")).isEqualTo("RD_TASK");
        assertThat(ReflectionTestUtils.<String>invokeMethod(interceptor, "module", batchDelete)).isEqualTo("RD_TASK");
        assertThat(ReflectionTestUtils.<String>invokeMethod(interceptor, "action", batchDelete, "POST", false)).isEqualTo("DELETE");
    }

    @Test
    void recognizesTheNewExportResources() {
        assertThat(ExportResource.fromPath("roles")).isEqualTo(ExportResource.ROLES);
        assertThat(ExportResource.fromPath("role-permissions")).isEqualTo(ExportResource.ROLE_PERMISSIONS);
        assertThat(ExportResource.fromPath("performance")).isEqualTo(ExportResource.PERFORMANCE);
    }
}

package com.prdmanage.module.rd;

import static com.prdmanage.module.access.TargetType.RD_PROJECT;
import static com.prdmanage.module.access.TargetType.RD_TASK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.export.ExportRequest;
import com.prdmanage.module.rd.RdTypes.Task;
import com.prdmanage.module.rd.RdTypes.TaskPackage;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;

class RdProgressTrackingUnitTest {
    private static final CurrentUser ACTOR = new CurrentUser(1, "reader", "读者", false);
    private static final LocalDate DATE = LocalDate.of(2026, 12, 1);
    private final ObjectMapper json = new ObjectMapper();
    private final ObjectAccessService scopes = new ObjectAccessService(null, null, null) {
        @Override
        public SqlScope scope(CurrentUser actor, TargetType type, String alias) {
            return new SqlScope(alias + ".id>=:scopeMin", Map.of("scopeMin", (type.ordinal() + 1L) * 10L));
        }
    };

    @Test
    void parsesMultipleStatusesAndRejectsUnknownValues() {
        assertThat(RdTaskFilter.parseStatuses("NOT_STARTED, IN_PROGRESS,NOT_STARTED"))
                .containsExactlyInAnyOrder(TaskStatus.NOT_STARTED, TaskStatus.IN_PROGRESS);
        assertThatThrownBy(() -> RdTaskFilter.parseStatuses("COMPLETED,UNKNOWN"))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.errorCode()).isEqualTo("VALIDATION_FAILED");
                    assertThat(error.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                });
    }

    @Test
    void keepsOrdinaryTaskScopeAndAppliesProjectScopeOnlyWhenRequested() throws Exception {
        var ordinary = RdTaskFilter.fromExport(json.readTree("{}")).query(ACTOR, scopes, DATE, 7);
        var visibleOnly = RdTaskFilter.fromExport(json.readTree("{\"visibleProjectOnly\":true}"))
                .query(ACTOR, scopes, DATE, 7);
        assertThat(ordinary.whereSql()).contains("t.id>=:scopeMin", "tree.archived=0")
                .doesNotContain("projFilter_", "p.status");
        assertThat(ordinary.projectVisibility()).isEqualTo("p.id>=:projFilter_scopeMin");
        assertThat(ordinary.sourceVisibility()).isEqualTo("issue.id>=:issueFilter_scopeMin");
        assertThat(visibleOnly.whereSql()).contains("t.id>=:scopeMin", "(p.id>=:projFilter_scopeMin)", "tree.archived=0")
                .doesNotContain("p.status");
    }

    @Test
    void composesRolePackageAndActiveFiltersAndKeepsProjectSort() throws Exception {
        var filter = RdTaskFilter.fromExport(json.readTree("""
                {"status":"COMPLETED,CANCELLED","participantId":"42","participantRole":"REVIEWER",
                 "unpackaged":true,"unassignedOwner":true,"activeProjectOnly":true}
                """));
        assertThat(filter.query(ACTOR, scopes, DATE, 7).whereSql())
                .contains("t.status IN (:statuses)", "participant.user_id=:participant", "participant.role='REVIEWER'",
                        "t.package_id IS NULL", "NOT EXISTS(SELECT 1 FROM t_rd_task_participant owner",
                        "owner.role='OWNER'", "(p.id>=:projFilter_scopeMin)", "p.status<>'CLOSED'");
        assertThat(RdTaskFilter.order(null, true)).isEqualTo("t.sort_order ASC, t.id ASC");
        assertThat(RdTaskFilter.order(null, false)).isEqualTo("t.update_time DESC, t.id DESC");
    }

    @Test
    void usesSameVisibleTaskCountsAcrossTheThreePackageEntrypoints() {
        var access = mock(ObjectAccessService.class);
        var mapper = mock(RdTaskPackageMapper.class);
        var taskScope = scopes.scope(ACTOR, RD_TASK, "t");
        var packageRow = mock(TaskPackage.class);
        when(access.scope(ACTOR, RD_TASK, "t")).thenReturn(taskScope);
        when(access.scope(ACTOR, RD_PROJECT, "proj")).thenReturn(scopes.scope(ACTOR, RD_PROJECT, "proj"));
        when(mapper.list(any(), eq(0L), eq(10), eq(taskScope))).thenReturn(List.of(packageRow));
        when(mapper.find(30L, 40L, taskScope)).thenReturn(Optional.of(packageRow));
        var service = new RdTaskPackageService(mapper, null, access, null, null, null,
                new TransactionTemplate(), null);

        assertThat(service.list(ACTOR, 30L, 1, 10).items()).containsExactly(packageRow);
        assertThat(service.listAll(ACTOR, null, 30L, 1, 10).items()).containsExactly(packageRow);
        assertThat(service.detail(ACTOR, 30L, 40L)).isSameAs(packageRow);
        verify(mapper, times(2)).list(any(), eq(0L), eq(10), eq(taskScope));
        verify(mapper).find(30L, 40L, taskScope);
    }

    @Test
    void exportsInProgressTaskWithTheCurrentChineseLabel() {
        var mapper = mock(RdTaskMapper.class);
        var clock = mock(BusinessClock.class);
        var row = mock(Task.class);
        when(clock.businessDate()).thenReturn(DATE);
        when(row.status()).thenReturn(TaskStatus.IN_PROGRESS);
        when(row.predecessors()).thenReturn(List.of());
        when(row.assistants()).thenReturn(List.of());
        when(row.reviewers()).thenReturn(List.of());
        when(mapper.list(any(), any(), eq(0L), eq(10), eq(DATE))).thenReturn(List.of(row));
        when(mapper.enrich(eq(List.of(row)), any())).thenReturn(List.of(row));
        var adapter = new RdTaskExportAdapter(mapper, scopes, clock, 7);
        var request = new ExportRequest(json.createObjectNode(), null, ExportRequest.Scope.CURRENT_PAGE,
                ExportRequest.Format.XLSX, 1, 10);
        var result = adapter.fetch(ACTOR, request, 0, 10);
        assertThat(result.rows().getFirst().get(result.columns().indexOf("状态"))).isEqualTo("研发中");
    }
}

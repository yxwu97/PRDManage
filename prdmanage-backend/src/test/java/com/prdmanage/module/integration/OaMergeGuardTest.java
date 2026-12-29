package com.prdmanage.module.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.integration.IntegrationMergeTypes.MergeItem;
import com.prdmanage.module.integration.IntegrationMergeTypes.ProjectMergeRequest;
import com.prdmanage.module.integration.IntegrationProjectMapper.ProjectState;
import com.prdmanage.module.system.OperationAudit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OaMergeGuardTest {
    @Test
    void locksAndChecksSourceProjectsBeforeAnyMoveEvenForAnAdmin() {
        var projects = mock(IntegrationProjectMapper.class);
        var merges = mock(IntegrationProjectMergeMapper.class);
        var audit = mock(OperationAudit.class);
        var service = new IntegrationProjectMergeService(projects, merges, mock(ObjectAccessService.class),
                mock(BusinessClock.class), audit, null);
        for (long id : List.of(1L, 2L)) {
            var state = mock(ProjectState.class);
            when(state.id()).thenReturn(id);
            when(state.name()).thenReturn("项目" + id);
            when(projects.state(id, " FOR UPDATE")).thenReturn(Optional.of(state));
        }
        when(merges.lockOaDependencies(List.of(2L))).thenReturn(true);
        var input = new ProjectMergeRequest(1L, List.of(new MergeItem(1L, 0L), new MergeItem(2L, 0L)));
        var actor = new CurrentUser(1L, "tester", "tester", true);
        assertThatThrownBy(() -> service.merge(actor, input)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.errorCode()).isEqualTo("DEPENDENCY_EXISTS"));
        verify(merges).lockOaDependencies(List.of(2L));
        verifyNoMoreInteractions(merges);
        verifyNoInteractions(audit);
    }
}

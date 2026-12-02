package com.prdmanage.module.rd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.rd.RdProjectLocks.ProjectState;
import com.prdmanage.module.rd.RdTaskMapper.DependencyRow;
import com.prdmanage.module.rd.RdTypes.Member;
import com.prdmanage.module.rd.RdTypes.ProjectStatus;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class RdTaskOrderAndPredecessorTest {
    private static final long PROJECT = 34L;
    private final RdTaskMapper tasks = mock(RdTaskMapper.class);
    private final RdTaskPredecessors graph = new RdTaskPredecessors(tasks);

    @Test
    void normalizesMultipleIdsInInputOrderAndKeepsLargeDecimalsExact() {
        long large = 9_007_199_254_741_003L;
        when(tasks.dependencyRows(PROJECT)).thenReturn(List.of(
                new DependencyRow(7, "0"), new DependencyRow(large, "0")));
        assertThat(graph.validate(PROJECT, null, " 9007199254741003， 7,7 ")).isEqualTo("9007199254741003,7");
        assertThat(graph.validate(PROJECT, null, " 0 ")).isEqualTo("0");
        assertThat(graph.validate(PROJECT, null, "")).isEqualTo("0");
        verify(tasks, times(1)).dependencyRows(PROJECT);
    }

    @Test
    void rejectsReferencesOutsideProjectAndSelfReferences() {
        when(tasks.dependencyRows(PROJECT)).thenReturn(List.of(new DependencyRow(7, "0")));
        assertInvalid(7L, "1", "当前项目");
        assertInvalid(7L, "7", "自身");
        assertInvalid(null, "0,7", "正整数");
        assertInvalid(null, "9999999999999999999", "有效范围");
    }

    @Test
    void rejectsTransitiveCycleAndTheSecondOpposingUpdate() {
        when(tasks.dependencyRows(PROJECT)).thenReturn(List.of(
                new DependencyRow(7, "8"), new DependencyRow(8, "9"), new DependencyRow(9, "0")));
        assertInvalid(9L, "7", "循环依赖");
        assertThat(graph.validate(PROJECT, 7L, "8,9")).isEqualTo("8,9");
        when(tasks.dependencyRows(PROJECT)).thenReturn(List.of(new DependencyRow(7, "0"), new DependencyRow(8, "0")));
        assertThat(graph.validate(PROJECT, 7L, "8")).isEqualTo("8");
        when(tasks.dependencyRows(PROJECT)).thenReturn(List.of(new DependencyRow(7, "8"), new DependencyRow(8, "0")));
        assertInvalid(8L, "7", "循环依赖");
    }

    @Test
    void removesNoMemberWhenTheyParticipateInAnUnfinishedTask() {
        long user = 5;
        var mapper = mock(RdMemberMapper.class);
        var locks = mock(RdProjectLocks.class);
        var actor = new CurrentUser(1, "admin", "管理员", true);
        var access = mock(ObjectAccessService.class);
        var state = new ProjectState(PROJECT, null, null, "项目", ProjectStatus.IN_PROGRESS,
                0, null, null, null, null, false);
        when(locks.acquire(Set.of(PROJECT), Set.of(PROJECT), false)).thenReturn(Map.of(PROJECT, state));
        when(mapper.find(eq(PROJECT), eq(user), any(), any())).thenReturn(Optional.of(
                new Member(user, "member", "成员", "部门", "ACTIVE", null, null, null, null, 0, 0, 0, 0, 0, 0)));
        when(mapper.openTasks(PROJECT, user)).thenReturn(List.of("TK-00001"));
        var members = new RdMemberService(mapper, locks, access, null, null, new BusinessClock());
        assertThatThrownBy(() -> members.delete(actor, PROJECT, user)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(e.errorCode()).isEqualTo("DEPENDENCY_EXISTS");
            assertThat(e.details()).containsKey("conflicts");
        });
        verify(mapper, never()).delete(PROJECT, user);
    }

    private void assertInvalid(Long current, String input, String message) {
        assertThatThrownBy(() -> graph.validate(PROJECT, current, input))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(error.errorCode()).isEqualTo("VALIDATION_FAILED");
                    assertThat(error.getMessage()).contains(message);
                    assertThat(error.details().get("fieldErrors"))
                            .isEqualTo(Map.of("predecessorTaskIds", error.getMessage()));
                });
    }
}

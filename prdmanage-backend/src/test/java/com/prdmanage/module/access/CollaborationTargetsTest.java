package com.prdmanage.module.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CollaborationTargetsTest {

    private static final CurrentUser ACTOR = new CurrentUser(1, "ADMIN", "管理员", true);
    private final CollaborationTargets targets = new CollaborationTargets(new ObjectAccessService(null, null, new TestScope()));

    @Test
    void groupedTypesUseIndependentScopesBeforeTheUnion() {
        var selected = targets.select(ACTOR, "TASK", null, null, "a_%!");
        assertTrue(selected.cte().contains("project_tree"));
        assertTrue(selected.cte().contains("source.id=:collaboration_RD_TASK_id OR source.id=:collaboration_RD_TASK_idMore"));
        assertTrue(selected.cte().contains("source.id=:collaboration_INTEGRATION_TASK_id"));
        assertEquals(Map.of("collaboration_RD_TASK_id", 3, "collaboration_RD_TASK_idMore", 7,
                "collaboration_INTEGRATION_TASK_id", 9, "collaborationKeyword", "%a!_!%!!%"), selected.parameters());
    }

    @Test
    void sameIdRequiresAnExplicitType() {
        assertThrows(ApiException.class, () -> targets.select(ACTOR, "PRODUCT", null, 12L, null));
        var selected = targets.select(ACTOR, "PRODUCT", TargetType.SOFTWARE_PRODUCT, 12L, null);
        assertTrue(selected.cte().contains("t_software_product"));
        assertFalse(selected.cte().contains("t_product"));
        assertEquals(Map.of("collaborationId", 12L), selected.parameters());
    }

    private static final class TestScope implements ObjectScopePolicy {

        @Override
        public boolean mayRead(CurrentUser actor, ObjectKey target) {
            return true;
        }

        @Override
        public SqlScope scope(CurrentUser actor, TargetType type, String alias) {
            return switch (type) {
                case RD_TASK -> new SqlScope(alias + ".id=:id OR " + alias + ".id=:idMore", Map.of("id", 3, "idMore", 7));
                case INTEGRATION_TASK -> new SqlScope(alias + ".id=:id", Map.of("id", 9));
                default -> new SqlScope("1=1", Map.of());
            };
        }
    }
}

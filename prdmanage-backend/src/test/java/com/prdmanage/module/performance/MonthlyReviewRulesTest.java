package com.prdmanage.module.performance;

import com.prdmanage.module.performance.review.ReviewTemplates;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class MonthlyReviewRulesTest {
    @Test void rolesAndWeights() {
        int count=0;
        for (String role : List.of("SUPPORT_MEMBER","SUPPORT_LEAD","RD_MEMBER","RD_LEAD")) {
            var lines=ReviewTemplates.lines(role);
            count+=lines.size();
            assertThat(lines).hasSize(role.endsWith("LEAD")?7:6);
            assertThat(lines.getFirst().weight()).isEqualTo(role.startsWith("RD")?20:50);
            assertThat(lines.getLast().weight()).isNull();
            assertThat(lines.stream().mapToInt(l -> l.weight()==null?0:l.weight()).sum()).isEqualTo(100);
            assertThat(lines).allMatch(l->l.score()==null && l.actual()==null);
        }
        assertThat(count).isEqualTo(26);
        assertThat(ReviewTemplates.lines(null)).isEmpty();
    }

    @Test void sameGroupPlusSelf() {
        var roles=Map.of(1L,"RD_LEAD",2L,"RD_LEAD",3L,"RD_MEMBER",4L,"SUPPORT_MEMBER");
        assertThat(ReviewTemplates.members(1L,roles)).containsExactlyInAnyOrder(1L,3L);
        assertThat(ReviewTemplates.members(2L,roles)).containsExactlyInAnyOrder(2L,3L);
        assertThat(ReviewTemplates.members(3L,roles)).containsExactly(3L);
    }
}

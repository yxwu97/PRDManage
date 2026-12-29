package com.prdmanage.module.issue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.module.issue.IssueObjectLinks.Links;
import com.prdmanage.module.issue.IssueTypes.Update;
import org.junit.jupiter.api.Test;

class IssueObjectLinksTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final Links original = new Links(1L, 2L, 3L, 4L);

    @Test
    void cannotInjectAnOaIdentityIntoManualCreation() throws Exception {
        for (String field : java.util.List.of("hasOaSource", "workflowType", "danh", "oaSource")) {
            var body = mapper.createObjectNode().put("type", "REQUIREMENT").put("title", "ordinary").put(field, "BSCM04");
            var input = mapper.treeToValue(body, IssueTypes.Create.class);
            assertThatThrownBy(input::requireManualIdentity).isInstanceOfSatisfying(ApiException.class,
                    error -> assertThat(error.errorCode()).isEqualTo("OA_SOURCE_READ_ONLY"));
        }
    }

    @Test
    void preservesOmittedAssociationsAndClearsExplicitNulls() throws Exception {
        Update input = mapper.readValue("""
                {"version":"0","integrationProjectId":"5","productId":null,"softwareProductId":null}
                """, Update.class);

        assertThat(original.edit(input)).isEqualTo(new Links(5L, null, 3L, null));
        assertThat(original.edit(mapper.readValue("{\"version\":\"0\"}", Update.class))).isEqualTo(original);
    }

    @Test
    void validatesExplicitIdentifiersAsPositiveDecimalStrings() throws Exception {
        Update numeric = mapper.readValue("{\"version\":\"0\",\"deviceModelId\":42}", Update.class);
        Update overflowing = mapper.readValue("""
                {"version":"0","softwareProductId":"9223372036854775808"}
                """, Update.class);

        assertThatThrownBy(() -> original.edit(numeric)).isInstanceOf(ApiException.class)
                .hasMessage("请提供十进制字符串标识");
        assertThatThrownBy(() -> original.edit(overflowing)).isInstanceOf(ApiException.class)
                .hasMessage("标识超出有效范围");
    }
}

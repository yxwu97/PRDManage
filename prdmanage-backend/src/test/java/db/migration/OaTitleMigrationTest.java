package db.migration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.nodes.Entities;
import org.junit.jupiter.api.Test;

class OaTitleMigrationTest {
    @Test
    void recoversLastAutomaticDescriptionWhenLatestRawRowsConflict() {
        var rows = new ObjectMapper().createArrayNode();
        rows.addObject().put("XIANGXMS", "新描述1");
        rows.addObject().put("XIANGXMS", "新描述2");
        String raw = "<p style='" + "a".repeat(200) + "'>完整工单标题</p>";
        String problem = "<p>" + Entities.escape(raw) + "</p>";
        assertThat(V5__clean_oa_issue_titles.original(rows, problem, raw.substring(0, 200))).isEqualTo(raw);
        assertThat(V5__clean_oa_issue_titles.original(rows, problem, "OA 42")).isNull();
    }

    @Test
    void skipsManuallyEditedTitle() throws Exception {
        String rows = "[{\"XIANGXMS\":\"<p>原始标题</p>\"}]";
        assertThat(V5__clean_oa_issue_titles.replacement("人工确认的标题", "<p>原始标题</p>", rows, "", "42")).isNull();
        assertThat(V5__clean_oa_issue_titles.replacement("<p>原始标题</p>", "<p>原始标题</p>", rows, "", "42"))
                .isEqualTo("原始标题");
    }
}

package com.prdmanage.module.issue;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.util.List;
import org.junit.jupiter.api.Test;

class OaIssueTitleTest {
    private static String title(String... descriptions) {
        var rows = JsonNodeFactory.instance.arrayNode();
        for (String raw : descriptions) rows.addObject().put("XIANGXMS", raw);
        return new OaIssueBatch.Item("42", List.of(), rows).title();
    }

    @Test
    void extractsVisibleTextBeforeTruncation() {
        String markup = "<p style='font-family:" + "x".repeat(220) + "'><span>湖南大学&nbsp;重扫</span>"
                + "<br>详见附件 &amp; 说明</p><style>p{color:red}</style><script>hidden</script>";
        assertThat(title(markup)).isEqualTo("湖南大学 重扫 详见附件 & 说明");
        String encoded = "&lt;p&gt;修复&amp;nbsp;问题&lt;/p&gt;";
        assertThat(title(encoded)).isEqualTo("修复 问题");
        assertThat(OaIssueText.html(OaIssueText.clean(encoded))).isEqualTo("<p>修复 问题</p>");
    }

    @Test
    void preservesPlainTextAndExistingLengthAndFallbackRules() {
        assertThat(title("List<T>  当 x < 2  且 y > 3")).isEqualTo("List<T> 当 x < 2 且 y > 3");
        assertThat(title("<p>" + "甲".repeat(199) + "😀乙</p>")).isEqualTo("甲".repeat(199));
        assertThat(title("甲".repeat(199) + " 乙")).isEqualTo("甲".repeat(199));
        assertThat(title("<p>&nbsp;<br><img src='a'></p>")).isEqualTo("OA 42");
        assertThat(title("第一行", "第二行")).isEqualTo("OA 42");
    }
}

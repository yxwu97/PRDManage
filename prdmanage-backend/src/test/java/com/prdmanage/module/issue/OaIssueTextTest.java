package com.prdmanage.module.issue;

import static org.assertj.core.api.Assertions.assertThat;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

class OaIssueTextTest {
    @Test
    void preservesComparisonsAndEscapesThemForDisplay() {
        String text = OaIssueText.clean("库存 < 10，阈值 > 20，A&amp;B");
        assertThat(text).isEqualTo("库存 < 10，阈值 > 20，A&B");
        String html = OaIssueText.html(text);
        assertThat(html).contains("&lt;", "&amp;");
        assertThat(Jsoup.parseBodyFragment(html).text()).isEqualTo(text);
    }

    @Test
    void removesOfficeFormattingAndRetainsNaturalBreaks() {
        String input = """
                <style>.MsoNormal { color: red }</style>
                <p class="MsoNormal"><span style="font-family:宋体">第一段<br>续行</span><o:p>&nbsp;</o:p></p>
                &lt;p&gt;&#160; 第二段&#x3000;正文 &lt;/p&gt;
                """;
        String text = OaIssueText.clean(input);
        assertThat(text).contains("第一段\n续行", "第二段 正文")
                .doesNotContain("MsoNormal", "<", "nbsp", "&#");
        assertThat(OaIssueText.html(text)).contains("<br>").doesNotContain("style", "<span");
    }

    @Test
    void discardsNonvisibleNodesAndWhitespaceOnlyContent() {
        String input = """
                <script>alert('script')</script><!-- comment --><svg><text>隐藏</text></svg>
                &lt;script&gt;escaped()&lt;/script&gt;<iframe>内嵌</iframe><p>&nbsp;<br></p>
                """;
        assertThat(OaIssueText.clean(input)).isEmpty();
        assertThat(OaIssueText.html("")).isEmpty();
    }
}

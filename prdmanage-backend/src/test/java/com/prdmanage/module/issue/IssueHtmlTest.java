package com.prdmanage.module.issue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.prdmanage.common.ApiException;
import org.junit.jupiter.api.Test;

class IssueHtmlTest {
    private final IssueHtml html = new IssueHtml();

    @Test
    void keepsOnlyCanonicalPrivateReferences() {
        var cleaned = html.sanitize("""
                <p>说明<script>alert(1)</script></p><img src="/api/files/91/preview" onerror="alert(2)">
                <img src="/api/files/91/preview" srcset="https://example.org/hit 1x">
                <img src="/api/files/91/preview?token=secret"><img src="//host/api/files/91/preview">
                <img src="data:image/png;base64,test"><svg><script>alert(3)</script></svg>
                <a href="javascript:alert(4)">链接</a>
                """, "problemHtml");
        assertThat(cleaned.imageIds()).containsExactly(91L);
        assertThat(cleaned.html()).contains("说明", "/api/files/91/preview")
                .doesNotContain("alert", "onerror", "srcset", "example.org", "secret", "//host", "data:image", "<svg");
    }

    @Test
    void acceptsAStandaloneAuthorizedImageAndRejectsOverflow() {
        assertThat(html.sanitize("<img src='/api/files/1/preview'>", "solutionHtml").imageIds()).containsExactly(1L);
        assertThatThrownBy(() -> html.sanitize("<img src='/api/files/9223372036854775808/preview'>", "solutionHtml"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsEmptyBodyAfterCleaning() {
        assertThatThrownBy(() -> html.sanitize("<script>alert(1)</script><img src='https://external'>", "problemHtml"))
                .isInstanceOf(ApiException.class);
    }
}

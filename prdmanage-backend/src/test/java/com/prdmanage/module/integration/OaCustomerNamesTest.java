package com.prdmanage.module.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.prdmanage.common.ApiException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OaCustomerNamesTest {
    @Test
    void clearsProjectNameSeparatorsAndTrimsEdges() {
        assertThat(OaCustomerNames.cleanProjectName("　城|区｜图书馆  ")).isEqualTo("城区图书馆");
        assertThat(OaCustomerNames.cleanProjectName(" |｜ ")).isEmpty();
        assertThat(OaCustomerNames.cleanProjectName(null)).isEmpty();
    }

    @Test
    void splitsBothSeparatorsAndDropsBlankNames() {
        assertThat(OaCustomerNames.split(" 甲｜ ｜乙 |　丙　 | ")).containsExactly("甲", "乙", "丙");
        assertThat(normalize(" ｜\t | 　")).isNull();
        assertThat(normalize(null)).isNull();
    }

    @Test
    void deduplicatesByNormalizedKeyAndKeepsFirstSpellingAndCase() {
        assertThat(normalize("　Ｎｏｒｔｈ  Ｌｉｂｒａｒｙ ｜North Library|north library|甲　乙|甲 乙"))
                .isEqualTo("Ｎｏｒｔｈ  Ｌｉｂｒａｒｙ|north library|甲　乙");
    }

    @Test
    void mergeIncludesCleanedProjectNamesAndSplitsAllStoredAliases() {
        assertThat(OaCustomerNames.merge(List.of(" 总|馆 ", " 分｜馆 ", "总馆"),
                Arrays.asList("主馆｜总馆", null, "分馆|校区|主馆")))
                .isEqualTo("总馆|分馆|主馆|校区");
    }

    @Test
    void enforcesBothLimitsAfterTrimmingAndCountsUnicodeCharacters() {
        String name = "𠮷".repeat(120);
        assertThat(normalize(" " + name + " ")).isEqualTo(name);
        assertThatThrownBy(() -> normalize(name + "字")).isInstanceOfSatisfying(ApiException.class,
                ex -> assertValidation(ex, "单项不能超过 120 个字符"));

        List<String> names = IntStream.range(10, 109).mapToObj(i -> i + "名".repeat(120 - ("" + i).length())).toList();
        String aliases = String.join("|", names) + "|" + "馆".repeat(21);
        assertThat(aliases).hasSize(12000);
        assertThat(normalize(aliases + "|" + names.getFirst())).isEqualTo(aliases);
        assertThatThrownBy(() -> OaCustomerNames.merge(List.of("主项目"), List.of(aliases)))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertValidation(ex, "合计不能超过 12000 个字符"));
    }

    private static String normalize(String raw) {
        return OaCustomerNames.normalizeAndValidate(raw, "oaCustomerNames");
    }

    private static void assertValidation(ApiException exception, String message) {
        assertThat(exception.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(exception.errorCode()).isEqualTo("VALIDATION_FAILED");
        assertThat(exception).hasMessageContaining(message);
    }
}

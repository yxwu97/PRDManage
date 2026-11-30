package com.prdmanage.module.issue;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Component;

@Component
public class IssueHtml {
    private static final Pattern FILE_PREVIEW = Pattern.compile("/api/files/([1-9][0-9]{0,18})/preview");
    private static final int MAX_HTML_CHARS = 262_144;
    private static final String REMOVED_ELEMENTS =
            "script,style,iframe,object,embed,svg,math,template,form,textarea,noscript,link,meta";
    private final Cleaner cleaner = new Cleaner(Safelist.basic()
            .addTags("div", "h1", "h2", "h3", "hr", "img")
            .addAttributes("img", "src", "alt", "title")
            .addEnforcedAttribute("a", "rel", "nofollow noopener noreferrer"));

    public Sanitized sanitize(String html, String field) {
        var sanitized = optionalSanitize(html, field);
        if (sanitized == null) {
            throw IssueChecks.field(field, html == null || html.isBlank() ? "请填写正文" : "请填写有效正文");
        }
        return sanitized;
    }

    public Sanitized optionalSanitize(String html, String field) {
        if (html == null || html.isBlank()) {
            return null;
        }
        if (html.length() > MAX_HTML_CHARS) {
            throw IssueChecks.field(field, "正文超出长度限制");
        }
        var input = Jsoup.parseBodyFragment(html);
        input.select(REMOVED_ELEMENTS).remove();
        var output = cleaner.clean(input);
        Set<Long> images = new LinkedHashSet<>();
        for (var image : output.body().select("img")) {
            var match = FILE_PREVIEW.matcher(image.attr("src"));
            if (match.matches()) {
                images.add(IssueChecks.id(match.group(1), field));
            } else {
                image.remove();
            }
        }
        if (images.isEmpty() && output.body().text().codePoints()
                .allMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp) || Character.getType(cp) == Character.FORMAT)) {
            return null;
        }
        output.outputSettings().prettyPrint(false);
        return new Sanitized(output.body().html(), List.copyOf(images));
    }

    public record Sanitized(String html, List<Long> imageIds) {
    }
}

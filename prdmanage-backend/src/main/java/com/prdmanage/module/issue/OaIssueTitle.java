package com.prdmanage.module.issue;

import java.util.Locale;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.parser.Parser;
import org.jsoup.parser.Tag;

/** Plain-text title derived from a single OA description. */
public final class OaIssueTitle {
    private static final Pattern SPACES = Pattern.compile("[\\p{javaWhitespace}\\p{Z}]+");
    private static final Pattern MARKUP = Pattern.compile("<!--|(?i:<!doctype\\s)|</?([a-zA-Z][a-zA-Z0-9:-]*)(?=[\\s/>])");

    private OaIssueTitle() {}

    public static String fromDescription(String raw, String danh) {
        String text;
        if (hasMarkup(raw)) {
            text = visibleText(raw);
        } else {
            text = Parser.unescapeEntities(raw, false);
            if (!text.equals(raw) && text.stripLeading().startsWith("<") && hasMarkup(text)) {
                text = visibleText(text);
            }
        }
        text = SPACES.matcher(text).replaceAll(" ").strip();
        if (text.isEmpty()) return "OA " + danh;
        if (text.length() <= 200) return text;
        int end = Character.isHighSurrogate(text.charAt(199)) ? 199 : 200;
        return text.substring(0, end).stripTrailing();
    }

    private static boolean hasMarkup(String value) {
        var tags = MARKUP.matcher(value);
        while (tags.find()) {
            String name = tags.group(1);
            if (name == null || name.equalsIgnoreCase("o:p") || Tag.isKnownTag(name.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    private static String visibleText(String html) {
        var body = Jsoup.parseBodyFragment(html).body();
        body.select("script,style,iframe,object,svg,template,noscript,title,head,[hidden]").remove();
        return body.text();
    }
}

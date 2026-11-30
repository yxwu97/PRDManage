package com.prdmanage.module.issue;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Entities;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;
import org.jsoup.parser.Tag;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

public final class OaIssueText {
    private static final Pattern ENCODED_TAG = Pattern.compile(
            "(?is)(?:&lt;|&#0*60;|&#x0*3c;)(/?([a-z][a-z0-9:-]*)(?:\\s+.*?)?\\s*/?)(?:&gt;|&#0*62;|&#x0*3e;)");
    private static final Pattern MARKUP = Pattern.compile("<!--|(?i:<!doctype\\s)|</?([a-zA-Z][a-zA-Z0-9:-]*)(?=[\\s/>])");
    private static final Pattern HORIZONTAL_SPACE = Pattern.compile("[\\p{Zs}\\t\\f\\x0b\\u200B\\uFEFF]+");
    private static final Pattern TEXT_ENTITY = Pattern.compile("(?i)&(?:amp;)*([a-z][a-z0-9]+|#[0-9]+|#x[0-9a-f]+);");
    private static final Pattern EXCESS_LINES = Pattern.compile("\\n{3,}");
    private static final Pattern HIDDEN_STYLE = Pattern.compile(
            "(?i)(?:^|;)\\s*(?:display\\s*:\\s*none|visibility\\s*:\\s*hidden|mso-hide\\s*:\\s*all)\\b");
    private static final String HIDDEN = "script,style,iframe,object,embed,svg,math,template,form,textarea,"
            + "noscript,head,title,meta,link,[hidden],[aria-hidden=true],xml";

    private OaIssueText() {}

    public static String clean(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String markup = prepareMarkup(raw);
        if (markup == null) return normalize(Parser.unescapeEntities(raw, false));
        var body = Jsoup.parseBodyFragment(markup).body();
        body.select(HIDDEN).remove();
        body.select("[style]").stream().filter(e -> HIDDEN_STYLE.matcher(e.attr("style")).find()).toList()
                .forEach(Node::remove);
        var visible = new StringBuilder();
        NodeTraversor.traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof TextNode text) visible.append(text.getWholeText());
                else if (node instanceof Element element && element.normalName().equals("br")) visible.append('\n');
                else if (block(node)) lineBreak(visible);
            }

            @Override
            public void tail(Node node, int depth) {
                if (block(node)) lineBreak(visible);
            }
        }, body);
        return normalize(visible.toString());
    }

    public static String html(String cleaned) {
        if (cleaned.isEmpty()) return "";
        return Arrays.stream(cleaned.split("\n\n"))
                .map(paragraph -> "<p>" + Entities.escape(paragraph).replace("\n", "<br>") + "</p>")
                .collect(Collectors.joining());
    }

    private static String prepareMarkup(String raw) {
        var encoded = ENCODED_TAG.matcher(raw);
        String decoded = encoded.replaceAll(match -> java.util.regex.Matcher.quoteReplacement(
                knownTag(match.group(2)) ? Parser.unescapeEntities(match.group(), false) : match.group()));
        var matcher = MARKUP.matcher(decoded);
        while (matcher.find()) {
            if (matcher.group(1) == null || knownTag(matcher.group(1))) return decoded;
        }
        return null;
    }

    private static boolean knownTag(String tag) {
        String name = tag.toLowerCase(Locale.ROOT);
        return Tag.isKnownTag(name) || name.equals("xml") || name.matches("(?:o|w|v|m|x|st1|st2):.+");
    }

    private static boolean block(Node node) {
        return node instanceof Element element && (element.isBlock() || element.normalName().equals("td")
                || element.normalName().equals("th"));
    }

    private static void lineBreak(StringBuilder value) {
        if (!value.isEmpty() && value.charAt(value.length() - 1) != '\n') value.append('\n');
    }

    private static String normalize(String text) {
        String spaces = TEXT_ENTITY.matcher(text).replaceAll(match -> {
            String decoded = Parser.unescapeEntities("&" + match.group(1) + ";", false);
            return HORIZONTAL_SPACE.matcher(decoded).matches() ? " " : java.util.regex.Matcher.quoteReplacement(match.group());
        });
        String lines = Arrays.stream(spaces.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1))
                .map(line -> HORIZONTAL_SPACE.matcher(line).replaceAll(" ").strip())
                .collect(Collectors.joining("\n"));
        return EXCESS_LINES.matcher(lines).replaceAll("\n\n").strip();
    }
}

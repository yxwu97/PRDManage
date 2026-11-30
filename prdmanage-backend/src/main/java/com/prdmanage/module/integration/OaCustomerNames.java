package com.prdmanage.module.integration;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

public final class OaCustomerNames {
    private static final Pattern SPACES = Pattern.compile("[\\p{javaWhitespace}\\p{Z}]+");
    private static final Pattern EDGE_SPACE = Pattern.compile("^[\\p{javaWhitespace}\\p{Z}]+|[\\p{javaWhitespace}\\p{Z}]+$");
    private static final Pattern SEPARATOR = Pattern.compile("[|｜]");
    private static final int NAME_LIMIT = 120;
    private static final int ALIASES_LIMIT = 12000;

    private OaCustomerNames() {}

    public static String cleanProjectName(String raw) {
        return raw == null ? "" : trim(SEPARATOR.matcher(raw).replaceAll(""));
    }

    public static List<String> split(String raw) {
        if (raw == null) return List.of();
        return SEPARATOR.splitAsStream(raw).map(OaCustomerNames::trim).filter(name -> !name.isEmpty()).toList();
    }

    public static String normalizeKey(String raw) {
        return SPACES.matcher(Normalizer.normalize(raw, Normalizer.Form.NFKC)).replaceAll(" ").strip();
    }

    public static String normalizeAndValidate(String raw, String field) {
        return join(split(raw), field);
    }

    public static String merge(List<String> projectNames, List<String> aliasTexts) {
        var names = new ArrayList<String>();
        projectNames.stream().map(OaCustomerNames::cleanProjectName).filter(name -> !name.isEmpty()).forEach(names::add);
        aliasTexts.forEach(text -> names.addAll(split(text)));
        return join(names, "oaCustomerNames");
    }

    private static String join(List<String> names, String field) {
        var unique = new LinkedHashMap<String, String>();
        for (String name : names) {
            if (length(name) > NAME_LIMIT) {
                throw IntegrationChecks.field(field, "OA关联客户名称单项不能超过 120 个字符，请精简后重试");
            }
            unique.putIfAbsent(normalizeKey(name), name);
        }
        if (unique.isEmpty()) return null;
        String result = String.join("|", unique.values());
        if (length(result) > ALIASES_LIMIT) {
            throw IntegrationChecks.field(field, "OA关联客户名称合计不能超过 12000 个字符，请先精简冗余别名");
        }
        return result;
    }

    static int length(String value) {
        return value.codePointCount(0, value.length());
    }

    private static String trim(String value) {
        return EDGE_SPACE.matcher(value).replaceAll("");
    }
}

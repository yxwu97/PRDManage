package com.prdmanage.module.presales;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.module.integration.OaCustomerNames;
import com.prdmanage.module.issue.OaIssueText;
import com.prdmanage.module.issue.OaIssueTitle;
import com.prdmanage.module.issue.OaWorkflowClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Pattern;

final class OaPresalesBatch {
    static final List<String> FIELDS = List.of("DANH", "SHENQRQ", "QICR", "SHENQR", "KEHMC", "RENWCLR",
            "KEFXQMS", "YIJIAN_RWFZR", "BAOGAO1", "LIUCZT", "GUIDRQ");
    private static final Pattern REMARK = Pattern.compile("（[^）]*）|\\([^)]*\\)");
    private static final Pattern OWNERS = Pattern.compile("[,，、；;\\r\\n]+");
    private static final Pattern EDGE_SPACE = Pattern.compile("^[\\p{javaWhitespace}\\p{Z}]+|[\\p{javaWhitespace}\\p{Z}]+$");

    enum State { EMPTY, VALID, INVALID }
    record Value<T>(T value, State state) {
        boolean invalid() { return state == State.INVALID; }
    }
    record Owners(List<String> names, boolean provided, boolean invalid) {}
    record Body(String title, String html) {}

    static List<Item> group(ArrayNode rows, OaWorkflowClient.Token token) {
        var unique = new LinkedHashMap<String, Item>();
        var items = new ArrayList<Item>();
        int line = 0;
        for (JsonNode row : rows) {
            token.check();
            String danh = EDGE_SPACE.matcher(row.path("DANH").asText("")).replaceAll("");
            Item item = validDanh(danh) ? unique.get(danh) : null;
            if (item == null) {
                item = new Item(danh, new ArrayList<>(), JsonNodeFactory.instance.arrayNode());
                items.add(item);
                if (validDanh(danh)) unique.put(danh, item);
            }
            item.numbers().add(++line);
            item.rows().add(row);
        }
        return items;
    }

    static boolean validDanh(String danh) {
        return !danh.isEmpty() && length(danh) <= 64;
    }

    static String stripPersonRemark(String raw) {
        return OaCustomerNames.normalizeKey(REMARK.matcher(Objects.requireNonNullElse(raw, "")).replaceAll(""));
    }

    static int length(String text) {
        return text.codePointCount(0, text.length());
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static LocalDate validDate(String input) {
        if (!input.matches("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}")) return null;
        try {
            return LocalDate.parse(input);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static <T> Value<T> unique(SortedSet<T> values) {
        return switch (values.size()) {
            case 0 -> new Value<>(null, State.EMPTY);
            case 1 -> new Value<>(values.first(), State.VALID);
            default -> new Value<>(null, State.INVALID);
        };
    }

    record Item(String danh, List<Integer> numbers, ArrayNode rows) {
        String digest() {
            byte[][] encodings = new byte[rows.size()][];
            for (int index = 0; index < rows.size(); index++) {
                var canonical = JsonNodeFactory.instance.arrayNode();
                for (String field : FIELDS) canonical.add(rows.get(index).get(field));
                encodings[index] = canonical.toString().getBytes(StandardCharsets.UTF_8);
            }
            Arrays.sort(encodings, Arrays::compareUnsigned);
            var sha = sha256();
            sha.update((byte) '[');
            for (int index = 0; index < encodings.length; index++) {
                if (index > 0) sha.update((byte) ',');
                sha.update(encodings[index]);
            }
            sha.update((byte) ']');
            return HexFormat.of().formatHex(sha.digest());
        }

        boolean differentRows() {
            for (int index = 1; index < rows.size(); index++) {
                for (String field : FIELDS) {
                    if (!Objects.equals(rows.get(0).path(field), rows.get(index).path(field))) return true;
                }
            }
            return false;
        }

        SortedSet<String> values(String field) {
            var values = new TreeSet<String>();
            for (var row : rows) {
                var value = EDGE_SPACE.matcher(row.path(field).asText("")).replaceAll("");
                if (!value.isEmpty()) values.add(value);
            }
            return values;
        }

        Value<LocalDate> date(String field) {
            var dates = new TreeSet<LocalDate>();
            for (String raw : values(field)) {
                LocalDate date = validDate(raw);
                if (date == null) return new Value<>(null, State.INVALID);
                dates.add(date);
            }
            return unique(dates);
        }

        Value<String> applicant() {
            var names = new TreeSet<String>();
            for (var row : rows) {
                String name = stripPersonRemark(row.path("SHENQR").asText(""));
                if (name.isEmpty() || length(name) > 120) return new Value<>(null, State.INVALID);
                names.add(name);
            }
            return unique(names);
        }

        Owners owners() {
            var names = new TreeSet<String>();
            boolean invalid = false;
            var provided = values("RENWCLR");
            for (String raw : provided) {
                for (String part : OWNERS.split(REMARK.matcher(raw).replaceAll(match ->
                        match.group().replaceAll("[,，、；;\\r\\n]", " ")))) {
                    if (part.isBlank()) continue;
                    String name = stripPersonRemark(part);
                    if (name.isEmpty() || length(name) > 120) invalid = true;
                    else names.add(name);
                }
            }
            return new Owners(List.copyOf(names), !provided.isEmpty(), invalid || !provided.isEmpty() && names.isEmpty());
        }

        Value<String> projectName() {
            var names = new TreeSet<String>();
            for (String raw : values("KEHMC")) {
                String normalized = OaCustomerNames.normalizeKey(OaCustomerNames.cleanProjectName(raw));
                if (normalized.isEmpty() || length(normalized) > 120) return new Value<>(null, State.INVALID);
                names.add(normalized);
            }
            return unique(names);
        }

        Value<String> archiveStatus() {
            return unique(values("LIUCZT"));
        }

        Body requirement() {
            var cleaned = cleaned("KEFXQMS");
            String title = cleaned.size() == 1 ? OaIssueTitle.fromDescription(cleaned.first(), danh) : "OA " + danh;
            return new Body(title, OaIssueText.html(String.join("\n\n", cleaned)));
        }

        Value<String> rich(String field) {
            var clean = unique(cleaned(field));
            return new Value<>(clean.value() == null ? null : OaIssueText.html(clean.value()), clean.state());
        }

        private SortedSet<String> cleaned(String field) {
            var values = new TreeSet<String>();
            for (String raw : values(field)) {
                String visible = OaIssueText.clean(raw);
                if (!visible.isEmpty()) values.add(visible);
            }
            return values;
        }
    }
}

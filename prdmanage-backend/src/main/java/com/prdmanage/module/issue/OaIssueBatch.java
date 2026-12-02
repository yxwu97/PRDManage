package com.prdmanage.module.issue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.module.integration.OaCustomerNames;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.function.Function;

final class OaIssueBatch {
    static final List<String> FIELDS = List.of("DANH", "SHENQRQ", "QICR", "SHENQR", "YUNWJC", "YUJJCRQ",
            "KEHMC", "CHANPXH", "YUJWCRQ", "XIANGXMS", "XIANGMJB", "WENTCLGCS", "YUNWCL", "XIUGDM",
            "RENWULX", "DINGZHIDJLX", "CHULIWENT02", "CHULIWENT03", "SHIJWCRQ", "LIUCZT", "GUIDRQ");
    private static final Pattern SPACES = Pattern.compile("[\\p{javaWhitespace}\\p{Z}]+");
    private static final Pattern PLACEHOLDER = Pattern.compile("[\\p{P}\\p{S}\\s]+", Pattern.UNICODE_CHARACTER_CLASS);

    private static final Pattern EDGE_SPACE = Pattern.compile("^[\\p{javaWhitespace}\\p{Z}]+|[\\p{javaWhitespace}\\p{Z}]+$");
    private static final Pattern DATE = Pattern.compile(
            "([0-9]{4})([-/])([0-9]{2})\\2([0-9]{2})(?:[Tt ]+[0-9]{1,2}:[0-9]{2}[^\\r\\n]*)?");
    private static final Pattern ENGINEER_SEPARATOR = Pattern.compile("[，,、；;\\r\\n]+");
    enum State { EMPTY, VALID, INVALID, CONFLICT }
    record Value<T>(T value, State state) {
        boolean present() { return state != State.EMPTY; }
        boolean invalid() { return present() && state != State.VALID; }
    }

    static List<Item> group(ArrayNode rows, OaWorkflowClient.Token token) {
        var unique = new LinkedHashMap<String, Item>();
        var items = new ArrayList<Item>();
        int number = 0;
        for (JsonNode row : rows) {
            token.check();
            String danh = trim(row.path("DANH").asText(""));
            Item item = validDanh(danh) ? unique.get(danh) : null;
            if (item == null) {
                item = new Item(danh, new ArrayList<>(), JsonNodeFactory.instance.arrayNode());
                items.add(item);
                if (validDanh(danh)) unique.put(danh, item);
            }
            item.numbers.add(++number);
            item.rows.add(row);
        }
        return items;
    }

    static boolean validDanh(String value) {
        return !value.isEmpty() && value.codePointCount(0, value.length()) <= 64;
    }

    static String customerName(String raw) {
        return SPACES.matcher(raw).replaceAll(" ").strip();
    }

    static String normalizedName(String raw) {
        return OaCustomerNames.normalizeKey(raw);
    }

    static String trim(String value) {
        return EDGE_SPACE.matcher(value).replaceAll("");
    }

    static String productCandidate(JsonNode row) {
        return productName(row.path("CHANPXH").asText(""));
    }

    private static String productName(String value) {
        var normalized = normalizedName(value);
        return normalized.isEmpty() || normalized.equals("1") || PLACEHOLDER.matcher(normalized).matches()
                ? "" : normalized;
    }

    private static LocalDate date(String raw) {
        var date = DATE.matcher(raw);
        if (!date.matches()) return null;
        try {
            var value = LocalDate.parse(date.group(1) + "-" + date.group(3) + "-" + date.group(4));
            return value.getYear() >= 1000 ? value : null;
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    record Problem(String title, String html) {}
    record Engineers(List<String> names, boolean invalid) {
        boolean empty() { return names.isEmpty() && !invalid; }
    }

    record Item(String danh, List<Integer> numbers, ArrayNode rows) {
        String digest() {
            List<byte[]> encodings = new ArrayList<>(rows.size());
            for (var row : rows) {
                ArrayNode canonical = JsonNodeFactory.instance.arrayNode();
                for (String field : FIELDS) canonical.add(row.get(field));
                encodings.add(canonical.toString().getBytes(StandardCharsets.UTF_8));
            }
            encodings.sort(Arrays::compareUnsigned);
            try {
                var sha = MessageDigest.getInstance("SHA-256");
                sha.update((byte) '[');
                for (int i = 0; i < encodings.size(); i++) {
                    if (i > 0) sha.update((byte) ',');
                    sha.update(encodings.get(i));
                }
                sha.update((byte) ']');
                return HexFormat.of().formatHex(sha.digest());
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        }

        SortedSet<String> values(String field) {
            var values = new TreeSet<String>();
            for (var row : rows) {
                String value = row.path(field).asText("");
                if (!value.isBlank()) values.add(value);
            }
            return values;
        }

        String originalCustomer() {
            var customers = values("KEHMC");
            if (customers.isEmpty()) return null;
            String name = customerName(customers.first());
            if (name.isEmpty() || customers.stream().anyMatch(value -> !name.equals(customerName(value)))) return null;
            return customers.first();
        }

        boolean differentRows() {
            if (rows.size() < 2) return false;
            for (var row : rows) {
                for (var field : FIELDS) {
                    if (!Objects.equals(rows.get(0).path(field), row.path(field))) return true;
                }
            }
            return false;
        }

        IssueTypes.Type type() {
            var types = values("RENWULX");
            return types.size() == 1 && types.first().strip().equals("问题") ? IssueTypes.Type.BUG : IssueTypes.Type.REQUIREMENT;
        }

        Value<String> projectName() {
            var names = new TreeSet<String>();
            for (String raw : values("KEHMC")) {
                if (normalizedName(raw).isEmpty()) continue;
                String name = normalizedName(OaCustomerNames.cleanProjectName(raw));
                if (name.isEmpty() || name.codePointCount(0, name.length()) > 120) {
                    return new Value<>(null, State.INVALID);
                }
                names.add(name);
            }
            return unique(names);
        }

        Value<String> name(String field) {
            return scalar(field, OaIssueBatch::normalizedName, true);
        }

        Value<String> text(String field) {
            return scalar(field, OaIssueBatch::trim, true);
        }

        Value<String> product() {
            return scalar("CHANPXH", OaIssueBatch::productName, true);
        }

        Value<String> solution() {
            return scalar("CHULIWENT03", OaIssueText::clean, false);
        }

        Value<LocalDate> date(String field) {
            var values = new TreeSet<LocalDate>();
            for (var raw : values(field)) {
                String text = trim(raw);
                if (text.isEmpty()) continue;
                var date = OaIssueBatch.date(text);
                if (date == null) return new Value<>(null, State.INVALID);
                values.add(date);
            }
            return unique(values);
        }

        Value<LocalDate> expectedCompletionDate() {
            var expected = date("YUJWCRQ");
            return expected.present() ? expected : date("YUJJCRQ");
        }

        Engineers engineers() {
            var engineers = new TreeSet<String>();
            boolean invalid = false;
            for (var row : rows) {
                String raw = row.path("WENTCLGCS").asText("");
                if (!trim(raw).isEmpty() && PLACEHOLDER.matcher(raw).matches()) {
                    invalid = true;
                    continue;
                }
                for (String name : ENGINEER_SEPARATOR.split(raw)) {
                    String normalized = normalizedName(name);
                    if (normalized.isEmpty()) continue;
                    if (normalized.codePointCount(0, normalized.length()) > 120
                            || PLACEHOLDER.matcher(normalized).matches()) {
                        invalid = true;
                    } else {
                        engineers.add(normalized);
                    }
                }
            }
            return new Engineers(List.copyOf(engineers), invalid);
        }

        private Value<String> scalar(String field, Function<String, String> normalize, boolean bounded) {
            var normalized = new TreeSet<String>();
            for (var row : rows) {
                String value = normalize.apply(row.path(field).asText(""));
                if (value.isEmpty()) continue;
                if (bounded && value.codePointCount(0, value.length()) > 120) return new Value<>(null, State.INVALID);
                normalized.add(value);
            }
            return unique(normalized);
        }

        private static <T> Value<T> unique(SortedSet<T> values) {
            if (values.isEmpty()) return new Value<>(null, State.EMPTY);
            if (values.size() > 1) return new Value<>(null, State.CONFLICT);
            return new Value<>(values.first(), State.VALID);
        }

        String title() {
            return problem().title();
        }

        Problem problem() {
            var descriptions = values("XIANGXMS");
            var cleaned = new TreeSet<String>();
            for (String raw : descriptions) {
                String visible = OaIssueText.clean(raw);
                if (!visible.isEmpty()) cleaned.add(visible);
            }
            String title = descriptions.size() == 1 && !cleaned.isEmpty()
                    ? OaIssueTitle.fromDescription(cleaned.first(), danh) : "OA " + danh;
            return new Problem(title, OaIssueText.html(String.join("\n\n", cleaned)));
        }
    }
}

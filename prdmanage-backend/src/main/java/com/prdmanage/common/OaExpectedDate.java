package com.prdmanage.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** A service-flow date can only inherit a previous verified OA value, never a business input. */
public record OaExpectedDate(String state, LocalDate date) {
    public static OaExpectedDate resolve(ArrayNode rows, LocalDate previous) {
        LocalDate seen = null;
        boolean cleared = false;
        for (JsonNode row : rows) {
            var fields = row.fields();
            while (fields.hasNext()) {
                var field = fields.next();
                if (!"YUJWCRQ".equalsIgnoreCase(field.getKey())) continue;
                var value = field.getValue();
                if (value.isNull() || value.isTextual() && value.textValue().isBlank()) {
                    cleared = true;
                    continue;
                }
                var raw = value.asText("").strip();
                if (!value.isTextual() || !raw.matches("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}")) {
                    return new OaExpectedDate("INVALID", previous);
                }
                try {
                    var parsed = LocalDate.parse(raw);
                    if (seen != null && !seen.equals(parsed)) return new OaExpectedDate("INVALID", previous);
                    seen = parsed;
                } catch (DateTimeParseException invalid) {
                    return new OaExpectedDate("INVALID", previous);
                }
            }
        }
        if (cleared && seen != null) return new OaExpectedDate("INVALID", previous);
        if (seen != null) return new OaExpectedDate("VALUE", seen);
        if (cleared) return new OaExpectedDate("CLEARED", null);
        return new OaExpectedDate(previous == null ? "MISSING" : "CARRIED", previous);
    }
}

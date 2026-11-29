package com.prdmanage.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

class JsonConfigurationTest {

    private final ObjectMapper mapper = mapper();

    @Test
    void preservesIdentifierPrecisionAndUtcEventTime() throws Exception {
        var payload = new Snapshot(
                Long.MAX_VALUE, 0L, LocalDateTime.of(2026, 11, 26, 16, 0), LocalDate.of(2026, 11, 27));
        var tree = mapper.readTree(mapper.writeValueAsString(payload));

        assertThat(tree.get("id").textValue()).isEqualTo("9223372036854775807");
        assertThat(tree.get("version").textValue()).isEqualTo("0");
        assertThat(tree.get("occurredAt").textValue()).isEqualTo("2026-11-26T16:00:00Z");
        assertThat(tree.get("businessDate").textValue()).isEqualTo("2026-11-27");
    }

    @Test
    void acceptsDecimalStringsAndRejectsNumericOrOverflowingIdentifiers() throws Exception {
        assertThat(mapper.readValue("{\"id\":\"9223372036854775807\",\"version\":\"0\"}", Key.class))
                .isEqualTo(new Key(Long.MAX_VALUE, 0L));
        assertThatThrownBy(() -> mapper.readValue("{\"id\":12,\"version\":\"0\"}", Key.class))
                .isInstanceOf(JsonMappingException.class);
        assertThatThrownBy(() -> mapper.readValue("{\"id\":\"9223372036854775808\",\"version\":\"0\"}", Key.class))
                .isInstanceOf(JsonMappingException.class);
    }

    private ObjectMapper mapper() {
        var builder = Jackson2ObjectMapperBuilder.json()
                .featuresToDisable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        new JsonConfiguration().decimalStrings().customize(builder);
        return builder.build();
    }

    record Snapshot(long id, Long version, LocalDateTime occurredAt, LocalDate businessDate) {
    }

    record Key(long id, Long version) {
    }
}

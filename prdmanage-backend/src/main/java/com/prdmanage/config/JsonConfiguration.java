package com.prdmanage.config;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class JsonConfiguration {

    @Bean
    Jackson2ObjectMapperBuilderCustomizer decimalStrings() {
        return builder -> builder.serializerByType(Long.class, ToStringSerializer.instance)
                .serializerByType(Long.TYPE, ToStringSerializer.instance)
                .serializerByType(LocalDateTime.class, new UtcDateTimeSerializer())
                .deserializerByType(Long.class, new DecimalLongDeserializer())
                .deserializerByType(Long.TYPE, new DecimalLongDeserializer());
    }

    private static final class DecimalLongDeserializer extends StdDeserializer<Long> {

        private DecimalLongDeserializer() {
            super(Long.class);
        }

        @Override
        public Long deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (parser.hasToken(JsonToken.VALUE_STRING)) {
                String value = parser.getText();
                if (value.matches("0|[1-9][0-9]{0,18}")) {
                    try {
                        return Long.parseLong(value);
                    } catch (NumberFormatException ignored) {
                        return (Long) context.handleWeirdStringValue(Long.class, value, "十进制字符串超出范围");
                    }
                }
            }
            return (Long) context.handleUnexpectedToken(Long.class, parser);
        }

    }

    private static final class UtcDateTimeSerializer extends StdSerializer<LocalDateTime> {

        private UtcDateTimeSerializer() {
            super(LocalDateTime.class);
        }

        @Override
        public void serialize(LocalDateTime value, JsonGenerator generator, SerializerProvider provider)
                throws IOException {
            generator.writeString(value.toInstant(ZoneOffset.UTC).toString());
        }
    }
}

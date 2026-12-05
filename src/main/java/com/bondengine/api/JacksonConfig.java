package com.bondengine.api;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import java.io.IOException;
import java.math.BigDecimal;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configures Jackson to serialize {@link BigDecimal} values as exact plain decimal strings
 * (never IEEE-754 floating-point numbers or scientific notation) for cross-client precision.
 */
@Configuration
public class JacksonConfig {

    /**
     * Registers a deterministic plain-string serializer for {@link BigDecimal}.
     *
     * @return Jackson module
     */
    @Bean
    public SimpleModule bigDecimalPlainStringModule() {
        SimpleModule module = new SimpleModule("BigDecimalPlainStringModule");
        module.addSerializer(BigDecimal.class, new JsonSerializer<>() {
            @Override
            public void serialize(BigDecimal value, JsonGenerator gen, SerializerProvider serializers)
                    throws IOException {
                if (value == null) {
                    gen.writeNull();
                } else {
                    gen.writeString(value.toPlainString());
                }
            }
        });
        return module;
    }
}

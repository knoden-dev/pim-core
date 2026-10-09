package com.knoden.pim.ai.prompt;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.converter.StructuredOutputConverter;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Default implementation of {@link OutputConverterFactory}.
 *
 * <p>Produces Spring AI {@link StructuredOutputConverter} instances that parse
 * LLM text responses into strongly-typed Java objects. The converters also generate
 * format instructions (JSON schema) to inject into prompts, guiding the model to
 * produce parseable output.
 *
 * <p><b>Supported conversions:</b>
 * <ul>
 *   <li><b>Single object</b> — {@code forType(MyClass.class)} → {@code MyClass}</li>
 *   <li><b>List of objects</b> — {@code forListOf(MyClass.class)} → {@code List<MyClass>}</li>
 *   <li><b>Custom schema</b> — {@code forSchema(jsonSchema, MyClass.class)} → {@code MyClass}</li>
 * </ul>
 *
 * <p><b>Usage pattern:</b>
 * <pre>{@code
 * StructuredOutputConverter<Product> converter =
 *         outputConverterFactory.forType(Product.class);
 *
 * String response = chatClient.prompt()
 *         .user(u -> u.text("Extract product details")
 *                     .param("format", converter.getFormat()))
 *         .call()
 *         .content();
 *
 * Product product = converter.convert(response);
 * }</pre>
 *
 * <p><b>Format instructions:</b> Call {@code converter.getFormat()} to get the
 * JSON schema string that should be included in your prompt. This tells the LLM
 * exactly what structure to produce.
 */
@Slf4j
@Component
public class DefaultOutputConverterFactory implements OutputConverterFactory {

    private final ObjectMapper objectMapper;

    public DefaultOutputConverterFactory(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    // ── OutputConverterFactory ────────────────────────────────────────────────

    @Override
    public <T> StructuredOutputConverter<T> forType(Class<T> targetType) {
        log.debug("Creating BeanOutputConverter for type: {}", targetType.getName());
        return new BeanOutputConverter<>(targetType);
    }

    @Override
    public <T> StructuredOutputConverter<List<T>> forListOf(Class<T> elementType) {
        log.debug("Creating list converter for element type: {}", elementType.getName());

        BeanOutputConverter<T> itemConverter = new BeanOutputConverter<>(elementType);
        JavaType listType = objectMapper.getTypeFactory().constructCollectionType(List.class, elementType);

        return new StructuredOutputConverter<List<T>>() {
            @Override
            public List<T> convert(String source) {
                try {
                    String cleaned = source.trim();
                    // Basic cleanup in case LLM wrapped it in markdown
                    if (cleaned.startsWith("```json")) {
                        cleaned = cleaned.substring(7);
                    } else if (cleaned.startsWith("```")) {
                        cleaned = cleaned.substring(3);
                    }
                    if (cleaned.endsWith("```")) {
                        cleaned = cleaned.substring(0, cleaned.length() - 3);
                    }
                    cleaned = cleaned.trim();

                    return objectMapper.readValue(cleaned, listType);
                } catch (Exception e) {
                    log.error("Failed to convert response to List<{}>: {}", elementType.getSimpleName(), e.getMessage());
                    throw new RuntimeException("Failed to convert list", e);
                }
            }

            @Override
            public String getFormat() {
                return """
                        Your response should be a JSON array where each element matches this structure:

                        """ + itemConverter.getFormat() + """

                        Return only the JSON array, no additional text.
                        """;
            }
        };
    }

    @Override
    public <T> StructuredOutputConverter<T> forSchema(String jsonSchema, Class<T> targetType) {
        log.debug("Creating schema-based converter for type: {}", targetType.getName());

        // Create a custom converter that uses the provided schema
        return new SchemaBasedOutputConverter<>(jsonSchema, targetType);
    }

    // ── Custom schema-based converter ──────────────────────────────────────────

    /**
     * Custom converter that uses a provided JSON schema instead of generating one
     * from the Java class structure.
     */
    private static class SchemaBasedOutputConverter<T> implements StructuredOutputConverter<T> {

        private final String jsonSchema;
        private final BeanOutputConverter<T> delegate;

        public SchemaBasedOutputConverter(String jsonSchema, Class<T> targetType) {
            this.jsonSchema = jsonSchema;
            this.delegate = new BeanOutputConverter<>(targetType);
        }

        @Override
        public T convert(String source) {
            // Delegate actual parsing to BeanOutputConverter
            return delegate.convert(source);
        }

        @Override
        public String getFormat() {
            // Return the custom schema instead of auto-generated one
            return """
                    Your response should be in JSON format.
                    The data structure should conform to the following JSON Schema:

                    ```json
                    %s
                    ```

                    Do not include any other text besides the JSON.
                    """.formatted(jsonSchema);
        }
    }
}

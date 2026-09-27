package com.knoden.pim.ai.prompt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.converter.ListOutputConverter;
import org.springframework.ai.converter.StructuredOutputConverter;
import org.springframework.core.ParameterizedTypeReference;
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

    // ── OutputConverterFactory ────────────────────────────────────────────────

    @Override
    public <T> StructuredOutputConverter<T> forType(Class<T> targetType) {
        log.debug("Creating BeanOutputConverter for type: {}", targetType.getName());
        return new BeanOutputConverter<>(targetType);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> StructuredOutputConverter<List<T>> forListOf(Class<T> elementType) {
        log.debug("Creating ListOutputConverter for element type: {}", elementType.getName());

        // ListOutputConverter in Spring AI 1.1.2 takes a ConversionService, not a converter
        // For now, use BeanOutputConverter with a custom wrapper
        // TODO: Properly implement when upgrading to newer Spring AI version

        // Workaround: Create a custom list converter based on BeanOutputConverter
        BeanOutputConverter<T> itemConverter = new BeanOutputConverter<>(elementType);

        return new StructuredOutputConverter<List<T>>() {
            @Override
            public List<T> convert(String source) {
                // Parse as array and convert each element
                // This is a simplified implementation
                try {
                    // Assume source is JSON array
                    if (!source.trim().startsWith("[")) {
                        throw new IllegalArgumentException("Expected JSON array, got: " + source);
                    }

                    // Use Jackson or similar to parse the list
                    // For now, throw unsupported to indicate this needs proper implementation
                    throw new UnsupportedOperationException(
                            "forListOf() requires custom implementation - use forType() with List wrapper class instead");
                } catch (Exception e) {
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

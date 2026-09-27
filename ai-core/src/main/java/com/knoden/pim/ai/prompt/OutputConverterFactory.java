package com.knoden.pim.ai.prompt;

import org.springframework.ai.converter.StructuredOutputConverter;

/**
 * Produces {@link StructuredOutputConverter} instances bound to PIM domain types,
 * mapping AI model text responses directly to strongly-typed Java objects such as
 * {@code PimProduct}, {@code PimAttribute}, {@code CategorySuggestion}, etc.
 *
 * <p>Spring AI hooks: {@code BeanOutputConverter}, {@code StructuredOutputConverter},
 * {@code ListOutputConverter}, {@code MapOutputConverter}
 */
public interface OutputConverterFactory {

    /**
     * Return a {@link StructuredOutputConverter} that deserializes the model's text
     * output into an instance of the given target type.
     *
     * <p>The converter also generates the format instructions injected into the prompt
     * (via {@code StructuredOutputConverter#getFormat()}) so the model knows the
     * expected JSON schema.
     *
     * @param <T>        target domain type
     * @param targetType class token for the desired output type
     * @return a converter ready to be passed to {@code ChatClient.call().entity(converter)}
     */
    <T> StructuredOutputConverter<T> forType(Class<T> targetType);

    /**
     * Return a converter for a generic list of the given element type.
     *
     * @param <T>         element type
     * @param elementType class token for the list element
     */
    <T> StructuredOutputConverter<java.util.List<T>> forListOf(Class<T> elementType);

    /**
     * Return a converter backed by a custom JSON schema string, useful when the
     * output shape differs from an existing domain class.
     *
     * @param jsonSchema  JSON Schema document describing the expected response shape
     * @param targetType  class to deserialize into (must be compatible with the schema)
     */
    <T> StructuredOutputConverter<T> forSchema(String jsonSchema, Class<T> targetType);
}
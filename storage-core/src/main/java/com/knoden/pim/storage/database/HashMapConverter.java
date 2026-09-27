// HashMapConverter.java
package com.knoden.pim.storage.database;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * JPA Converter for storing {@code Map<String, String>} as JSON in database.
 * Handles conversion between Map and JSON string representation.
 *
 * <p>Features:
 * <ul>
 *   <li>Bidirectional conversion between Map and JSON</li>
 *   <li>Null-safe operations</li>
 *   <li>Error handling with logging</li>
 *   <li>Spring managed ObjectMapper injection</li>
 * </ul>
 */
@Slf4j
@Component
@Converter(autoApply = true)
public class HashMapConverter implements AttributeConverter<Map<String, String>, String> {

    private final ObjectMapper objectMapper;

    @Autowired
    public HashMapConverter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Converts Map to JSON string for database storage.
     *
     * @param metadata the map to convert
     * @return JSON string representation or null if conversion fails
     */
    @Override
    public String convertToDatabaseColumn(Map<String, String> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return null;
        }

        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (Exception e) {
            log.error("Error converting metadata map to JSON: {}", e.getMessage());
            log.debug("Conversion error details:", e);
            return null;
        }
    }

    /**
     * Converts JSON string from database to Map.
     *
     * @param dbData the JSON string to convert
     * @return Map representation or empty map if conversion fails
     */
    @Override
    public Map<String, String> convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isEmpty()) {
            return Collections.emptyMap();
        }

        try {
            return objectMapper.readValue(dbData,
                    new TypeReference<HashMap<String, String>>() {});
        } catch (Exception e) {
            log.error("Error converting JSON to metadata map: {}", e.getMessage());
            log.debug("Conversion error details:", e);
            return Collections.emptyMap();
        }
    }
}
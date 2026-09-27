package com.knoden.pim.storage.file;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Utility for generating human-readable markdown from structured conversation JSON.
 * Transforms structured message data into journal-style markdown format.
 */
@Slf4j
@Component
public class ConversationMarkdownGenerator {

    private static final DateTimeFormatter TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                    .withZone(ZoneId.systemDefault());

    private final ObjectMapper objectMapper;

    public ConversationMarkdownGenerator(final ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Generates markdown from structured JSON messages.
     *
     * @param messagesJson JSON string containing array of messages
     * @param metadata additional metadata to include in frontmatter
     * @return markdown-formatted conversation
     */
    public String generateMarkdown(final String messagesJson, final Map<String, String> metadata) {
        try {
            List<Map<String, Object>> messages = objectMapper.readValue(
                    messagesJson,
                    new TypeReference<List<Map<String, Object>>>() {}
            );

            return buildMarkdown(messages, metadata);
        } catch (Exception e) {
            log.error("Failed to parse messages JSON for markdown generation", e);
            return generateFallbackMarkdown(messagesJson, metadata);
        }
    }

    /**
     * Builds markdown structure from parsed messages.
     */
    private String buildMarkdown(final List<Map<String, Object>> messages,
                                  final Map<String, String> metadata) {
        StringBuilder markdown = new StringBuilder();

        // Frontmatter
        markdown.append("---\n");
        if (metadata != null) {
            metadata.forEach((key, value) ->
                    markdown.append(key).append(": ").append(value).append("\n")
            );
        }
        markdown.append("---\n\n");

        // Title
        markdown.append("# AI Conversation\n\n");

        // Messages
        for (Map<String, Object> message : messages) {
            String role = (String) message.get("role");
            String content = (String) message.get("content");
            Object timestampObj = message.get("timestamp");

            markdown.append("## ").append(formatRole(role)).append("\n");

            if (timestampObj != null) {
                Instant timestamp = parseTimestamp(timestampObj);
                if (timestamp != null) {
                    markdown.append("*").append(TIMESTAMP_FORMATTER.format(timestamp)).append("*\n\n");
                }
            }

            markdown.append(content).append("\n\n");
            markdown.append("---\n\n");
        }

        return markdown.toString();
    }

    /**
     * Formats role for display in markdown.
     */
    private String formatRole(final String role) {
        if (role == null) return "Unknown";
        return switch (role.toUpperCase()) {
            case "USER" -> "👤 User";
            case "AI", "ASSISTANT" -> "🤖 AI Assistant";
            default -> role;
        };
    }

    /**
     * Parses timestamp from various possible formats.
     */
    private Instant parseTimestamp(final Object timestampObj) {
        try {
            if (timestampObj instanceof String) {
                return Instant.parse((String) timestampObj);
            } else if (timestampObj instanceof Long) {
                return Instant.ofEpochMilli((Long) timestampObj);
            } else if (timestampObj instanceof Integer) {
                return Instant.ofEpochMilli(((Integer) timestampObj).longValue());
            }
        } catch (Exception e) {
            log.warn("Failed to parse timestamp: {}", timestampObj, e);
        }
        return null;
    }

    /**
     * Generates fallback markdown when JSON parsing fails.
     */
    private String generateFallbackMarkdown(final String content, final Map<String, String> metadata) {
        StringBuilder markdown = new StringBuilder();

        markdown.append("---\n");
        if (metadata != null) {
            metadata.forEach((key, value) ->
                    markdown.append(key).append(": ").append(value).append("\n")
            );
        }
        markdown.append("parseError: true\n");
        markdown.append("---\n\n");

        markdown.append("# AI Conversation (Raw)\n\n");
        markdown.append("```\n");
        markdown.append(content);
        markdown.append("\n```\n");

        return markdown.toString();
    }
}

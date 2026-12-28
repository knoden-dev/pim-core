package com.knoden.pim.ai.skill;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.knoden.aisl.annotation.AislParam;
import com.knoden.pim.events.data.ConversationResponse;
import com.knoden.aisl.runtime.dto.SkillRefinementResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Worker: looks up an AISL-generated skill bean by name and invokes its single declared action
 * reflectively. aisl-runtime's .aisl files are the sole source of truth for these skills —
 * AislGenerator emits each as a plain ByteBuddy-woven {@code @Component} class under
 * com.knoden.aisl.generated, with no shared Java interface and a skill-specific method name
 * (e.g. "reflect", "draft"), returning raw String output so aisl-runtime itself stays agnostic
 * of PIM's domain types. This adapter is the one place in PIM that bridges that shape back to
 * the structured {@link SkillRefinementResponse} the rest of the app expects. Most skills parse
 * as {@link ConversationResponse}; a skill whose .aisl contract adds its own structured data
 * (e.g. PlanSkill's planItems) parses as its own dedicated type instead — see the
 * {@link #invoke(String, List, Map, Class)} overload.
 */
@Slf4j
@Service
public class AislSkillAdapter {

    // Local models (gemma4:26b included) routinely wrap JSON output in a markdown code fence
    // despite an explicit "no conversational text before or after the JSON" instruction. The
    // old interface-based path went through Spring AI's own structured-output converter (via
    // ChatClient.entity(...)), which tolerates this; our raw String output does not, so we
    // strip it ourselves before parsing.
    private static final Pattern MARKDOWN_JSON_FENCE = Pattern.compile(
            "^```(?:json)?\\s*\\n(.*)\\n```\\s*$", Pattern.DOTALL);

    // Observed in production: the model occasionally appends a stray suffix to a known field
    // name (e.g. "editedMarkdown pretty_format") while otherwise producing valid JSON — repair
    // that before parsing rather than losing the whole response to an UnrecognizedPropertyException.
    private static final Pattern KNOWN_KEY_WITH_SUFFIX = Pattern.compile(
            "\"(editedMarkdown|followUpQuestions|skillFinished)[^\"]*\"\\s*:");

    // Also observed (gemma4, Author's skill, whose own object comes last in its reply): a complete
    // reply that stops one "}" short, the model closing the inner object and ending there. Brackets
    // still open at the end, outside any string, are closed before parsing (see closeUnclosed). A
    // reply cut off inside a string is not repaired: that is real truncation, and gets the retry.

    // Also observed (gemma4, a skill whose text has several lines): a real line break inside a
    // string, where JSON wants \n, on both attempts, which lost a good answer. Line breaks, tabs and
    // other control characters inside a string are escaped before parsing (see escapeControls).

    // Also observed (gpt-oss:120b, a skill whose text has several lines): the text as a JSON array of
    // its lines, on both attempts, which lost a good answer. The lines are joined into the one text
    // the envelope asks for (see joinTextList).

    // Also observed: outright malformed JSON syntax (not just a mistyped key), which a retry has
    // reliably recovered from in practice — local models are non-deterministic enough that the
    // same prompt can produce clean JSON on a second attempt.
    private static final int MAX_ATTEMPTS = 2;

    private static final String TEXT_FIELD = "editedMarkdown";

    private final ApplicationContext context;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    public AislSkillAdapter(ApplicationContext context, ObjectMapper objectMapper, Validator validator) {
        this.context = context;
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    public ConversationResponse invoke(String skill, List<com.knoden.pim.events.data.ConversationTurn> conversationHistory) {
        return invoke(skill, conversationHistory, Map.of(), ConversationResponse.class);
    }

    /** Same as {@link #invoke(String, List)}, with structured {@code @AislParam} overrides — see {@link #invoke(String, List, Map, Class)}. */
    public ConversationResponse invoke(String skill, List<com.knoden.pim.events.data.ConversationTurn> conversationHistory,
                                           Map<String, String> paramOverrides) {
        return invoke(skill, conversationHistory, paramOverrides, ConversationResponse.class);
    }

    /**
     * Resolves each declared {@code @AislParam} by its semantic name (e.g. "managementStyle")
     * against {@code paramOverrides} rather than always passing blank — the structured
     * alternative to steering a skill via prose baked into the conversation text, matched to the
     * generated method's actual parameter. Parses the result as {@code responseType} rather than
     * always {@link ConversationResponse}, for the rare skill (e.g. PlanSkill) whose .aisl
     * contract declares its own structured fields beyond the shared envelope.
     */
    public <T extends SkillRefinementResponse> T invoke(String skill, List<com.knoden.pim.events.data.ConversationTurn> conversationHistory,
                                                         Map<String, String> paramOverrides, Class<T> responseType) {
        return this.<T>invokeParsed(skill, conversationHistory, paramOverrides, objectMapper.readerFor(responseType)).value();
    }

    /**
     * The shared envelope plus the skill's whole answer as JSON (fence stripped, known key typos
     * repaired), for {@code SkillMessage.Reply#skillJson}: an app reads its own skill's extra
     * fields from it, so the AI module never needs the app's types.
     */
    public SkillOutput invokeWithJson(String skill, List<com.knoden.pim.events.data.ConversationTurn> conversationHistory,
                                      Map<String, String> paramOverrides) {
        // The envelope ignores the skill's own fields (they're why this variant exists); the JSON
        // keeps them for the app.
        Parsed<ConversationResponse> parsed = invokeParsed(skill, conversationHistory, paramOverrides,
                objectMapper.readerFor(ConversationResponse.class).without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES));
        return new SkillOutput(parsed.value(), parsed.json());
    }

    /** A skill's parsed envelope and the JSON it was parsed from. */
    public record SkillOutput(ConversationResponse response, String json) {}

    private record Parsed<T>(T value, String json) {}

    private <T extends SkillRefinementResponse> Parsed<T> invokeParsed(String skill, List<com.knoden.pim.events.data.ConversationTurn> conversationHistory,
                                                                       Map<String, String> paramOverrides, ObjectReader reader) {
        Object bean = resolveBean(skill);
        Method action = resolveActionMethod(bean, skill);
        String input = flattenHistory(skill, conversationHistory);

        // Arg 0 is always the flattened user input; any declared @AislParam parameters follow
        // it. Each parameter's @AislParam.value() gives its semantic name — if paramOverrides
        // has a matching entry, pass it directly; otherwise pass blank and let
        // AislInterceptor.resolveParam substitute the parameter's own declared default.
        Parameter[] parameters = action.getParameters();
        Object[] args = new Object[parameters.length];
        args[0] = input;
        for (int i = 1; i < parameters.length; i++) {
            AislParam paramMeta = parameters[i].getAnnotation(AislParam.class);
            String paramName = paramMeta != null ? paramMeta.value() : null;
            args[i] = paramName != null ? paramOverrides.getOrDefault(paramName, "") : "";
        }

        String lastRawJson = null;
        Exception lastFailure = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            String rawJson = invokeAction(bean, action, args, skill);
            try {
                String json = joinTextList(closeUnclosed(escapeControls(repairKnownKeyTypos(stripMarkdownFence(rawJson)))));
                T parsed = reader.readValue(json);
                Set<ConstraintViolation<T>> violations = validator.validate(parsed);
                if (violations.isEmpty()) {
                    return new Parsed<>(parsed, json);
                }
                lastRawJson = rawJson;
                lastFailure = new ConstraintViolationException(violations);
                log.warn("Generated skill {} returned JSON that failed validation on attempt {}/{}: {}",
                        skill, attempt, MAX_ATTEMPTS, describeViolations(violations));
            } catch (JsonProcessingException e) {
                lastRawJson = rawJson;
                lastFailure = e;
                log.warn("Generated skill {} returned unparseable JSON on attempt {}/{}: {}",
                        skill, attempt, MAX_ATTEMPTS, e.getMessage());
            }
        }
        throw new SkillOutputException(skill, lastRawJson, lastFailure);
    }

    private <T> String describeViolations(Set<ConstraintViolation<T>> violations) {
        return violations.stream()
                .map(v -> v.getPropertyPath() + " " + v.getMessage())
                .collect(Collectors.joining(", "));
    }

    private String invokeAction(Object bean, Method action, Object[] args, String skill) {
        try {
            return (String) action.invoke(bean, args);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException("Failed to invoke generated skill action for " + skill, e);
        }
    }

    private String stripMarkdownFence(String raw) {
        String trimmed = raw.strip();
        Matcher matcher = MARKDOWN_JSON_FENCE.matcher(trimmed);
        if (matcher.matches()) {
            return matcher.group(1).strip();
        }
        // No fence - fall back to the first balanced-looking {...} span, so prose wrapped around
        // the JSON object (not just around a fenced block) doesn't sink the whole response.
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        return (start >= 0 && end > start) ? trimmed.substring(start, end + 1) : trimmed;
    }

    private String repairKnownKeyTypos(String json) {
        return KNOWN_KEY_WITH_SUFFIX.matcher(json).replaceAll("\"$1\":");
    }

    /** Escapes the control characters inside strings, which JSON doesn't allow as they are; the rest, valid JSON included, is unchanged. */
    static String escapeControls(String json) {
        StringBuilder fixed = new StringBuilder(json.length() + 16);
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString && c < ' ') {
                // After a lone backslash, that backslash already starts the escape.
                if (!escaped) {
                    fixed.append('\\');
                }
                fixed.append(switch (c) {
                    case '\n' -> "n";
                    case '\r' -> "r";
                    case '\t' -> "t";
                    default -> String.format("u%04x", (int) c);
                });
                escaped = false;
                continue;
            }
            if (c == '"' && !escaped) {
                inString = !inString;
            }
            escaped = inString && c == '\\' && !escaped;
            fixed.append(c);
        }
        return fixed.toString();
    }

    /** Appends the closers for brackets still open at the end, unless the text ends inside a string. */
    static String closeUnclosed(String json) {
        Deque<Character> closers = new ArrayDeque<>();
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '{') {
                closers.push('}');
            } else if (c == '[') {
                closers.push(']');
            } else if ((c == '}' || c == ']') && !closers.isEmpty()) {
                closers.pop();
            }
        }
        if (inString || closers.isEmpty()) {
            return json;
        }
        StringBuilder closed = new StringBuilder(json);
        closers.forEach(closed::append);
        return closed.toString();
    }

    /**
     * An editedMarkdown sent as a list of texts becomes one text, a line for each; any other JSON comes
     * back unchanged, as does a list that is empty or holds anything but text, which gets the retry.
     */
    private String joinTextList(String json) throws JsonProcessingException {
        // Decimals as written: an app reads its own fields from this JSON.
        JsonNode root = objectMapper.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(json);
        if (!(root instanceof ObjectNode envelope) || !(envelope.get(TEXT_FIELD) instanceof ArrayNode lines) || lines.isEmpty()) {
            return json;
        }
        List<String> texts = new ArrayList<>();
        for (JsonNode line : lines) {
            if (!line.isTextual()) {
                return json;
            }
            texts.add(line.textValue());
        }
        envelope.put(TEXT_FIELD, String.join("\n", texts));
        return objectMapper.writeValueAsString(envelope);
    }

    /** Whether {@code skill}'s action declares the param {@code name} (false for an unknown skill). */
    public boolean declaresParam(String skill, String name) {
        try {
            return Arrays.stream(resolveActionMethod(resolveBean(skill), skill).getParameters())
                    .map(parameter -> parameter.getAnnotation(AislParam.class))
                    .anyMatch(param -> param != null && name.equals(param.value()));
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private Object resolveBean(String skill) {
        try {
            return context.getBean(skill);
        } catch (NoSuchBeanDefinitionException e) {
            throw new IllegalStateException("No skill bean registered for '" + skill + "'", e);
        }
    }

    private Method resolveActionMethod(Object bean, String skill) {
        List<Method> candidates = Arrays.stream(bean.getClass().getDeclaredMethods())
                .filter(m -> !m.isSynthetic() && !m.isBridge())
                .toList();
        if (candidates.size() != 1) {
            throw new IllegalStateException("Expected exactly one declared action method on generated skill bean '"
                    + skill + "', found " + candidates.size());
        }
        return candidates.getFirst();
    }

    // AISL's own runtime input validation hard-rejects any skill input over 10,000 characters
    // (AislInterceptor#validateInput) - confirmed live as a real failure for a long-running,
    // many-visit conversation (Obra's discovery conversation in particular is explicitly
    // designed to span multiple separate visits and resend its full history every turn - see
    // ObraDiscoverySkill.aisl). Capped comfortably below that hard limit, not right up against
    // it, since flattenHistory can't predict what other prompt text AISL's own template wraps
    // around this input.
    private static final int MAX_HISTORY_CHARS = 9000;

    /** Keeps the MOST RECENT messages that fit under {@link #MAX_HISTORY_CHARS}, dropping the
     * oldest turns first - recency is what actually matters for a skill continuing its own prior
     * questions, so silently truncating old context is the right failure mode here, not throwing
     * or crashing the turn the way sending the raw unbounded history did. */
    private String flattenHistory(String skill, List<com.knoden.pim.events.data.ConversationTurn> history) {
        List<String> kept = new ArrayList<>();
        int total = 0;
        for (int i = history.size() - 1; i >= 0; i--) {
            com.knoden.pim.events.data.ConversationTurn message = history.get(i);
            String line = message.role() + ": " + message.content();
            int addedLength = line.length() + (kept.isEmpty() ? 0 : 1); // +1 for the joining newline
            if (total + addedLength > MAX_HISTORY_CHARS) {
                if (kept.isEmpty()) {
                    // Even the single most recent message alone is over budget - include a
                    // truncated tail of it rather than sending nothing at all. Warned: the start
                    // it drops can be what the skill needs most (PIM Assessor's question lost its
                    // objective this way), so a caller should size its input to fit.
                    log.warn("Skill {} input of {} characters cut to its last {}: the caller should send less",
                            skill, line.length(), MAX_HISTORY_CHARS);
                    kept.add(line.substring(line.length() - MAX_HISTORY_CHARS));
                }
                break;
            }
            kept.add(line);
            total += addedLength;
        }
        Collections.reverse(kept);
        return String.join("\n", kept);
    }

    /**
     * Combines a skill turn's editedMarkdown + followUpQuestions into one display string, for
     * callers (Calendar/Worklog conversation responses) whose wire format is a flat String
     * rather than the full structured object Diary passes across the bus.
     */
    public static String formatForDisplay(SkillRefinementResponse response) {
        StringBuilder combined = new StringBuilder();
        if (response.editedMarkdown() != null && !response.editedMarkdown().isBlank()) {
            combined.append(response.editedMarkdown());
        }
        if (response.followUpQuestions() != null && !response.followUpQuestions().isEmpty()) {
            if (!combined.isEmpty()) {
                combined.append("\n\n");
            }
            combined.append("Follow-up questions:\n");
            response.followUpQuestions().forEach(q -> combined.append("- ").append(q).append("\n"));
        }
        return combined.toString().trim();
    }
}

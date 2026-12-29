package com.knoden.pim.ai;

import com.knoden.pim.events.AiPlace;
import com.knoden.pim.profile.ProfileContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Tells it from what {@link AiConfiguration} answers with: the person's own key when they have one
 * ({@link UserKeyChatModel}), else the configured remote service or Ollama's address. An Ollama on this computer still
 * sends a request out when its model is one of Ollama's cloud models ("gpt-oss:120b-cloud"). An address that can't be
 * told to be the person's own network counts as outside.
 */
@Component
public class DefaultAiPlace implements AiPlace {

    static final String OLLAMA_CLOUD = "Ollama Cloud";
    private static final Pattern CLOUD_MODEL = Pattern.compile("(?i).*[:-]cloud");
    /** Names that exist only on a network of one's own. */
    private static final Pattern OWN_NAME = Pattern.compile("(?i)[^.:\\[\\]]*\\p{L}[^.:\\[\\]]*|.+\\.(?:localhost|local|internal|lan|home\\.arpa)");

    private final Environment environment;
    private final ChatModelChoice model;
    private final ObjectProvider<UserAiKeys> keys;

    public DefaultAiPlace(Environment environment, ChatModelChoice model, ObjectProvider<UserAiKeys> keys) {
        this.environment = environment;
        this.model = model;
        this.keys = keys;
    }

    @Override
    public Optional<String> outside() {
        if ("REMOTE".equalsIgnoreCase(environment.getProperty("pim.ai.backend.type", "HOSTED"))) {
            return outside(environment.getProperty("spring.ai.openai.base-url", ""));
        }
        if (environment.getProperty("pim.ai.user-keys.enabled", Boolean.class, false) && ownKey()) {
            return outside(environment.getProperty("pim.ai.user-keys.base-url", ""));
        }
        if (CLOUD_MODEL.matcher(model.current()).matches()) {
            return Optional.of(OLLAMA_CLOUD);
        }
        return outside(environment.getProperty("spring.ai.ollama.base-url", "http://localhost:11434"));
    }

    /** As UserKeyChatModel decides it: from the bound profile only. */
    private boolean ownKey() {
        String profile = ProfileContext.get();
        UserAiKeys saved = keys.getIfAvailable();
        return profile != null && saved != null && saved.key(profile).filter(key -> !key.isBlank()).isPresent();
    }

    /**
     * The service at {@code address}, named for people, unless it is on this computer or the person's own network. For an
     * edition's page that warns before such a service is chosen; the app's own answer is {@link #outside()}.
     */
    public static Optional<String> outside(String address) {
        String host;
        try {
            host = URI.create(address.strip()).getHost();
        } catch (IllegalArgumentException e) {
            host = null;
        }
        if (host == null) {
            return Optional.of("an AI service");
        }
        if (own(host)) {
            return Optional.empty();
        }
        String name = host.toLowerCase(Locale.ROOT);
        return Optional.of(name.equals("ollama.com") || name.endsWith(".ollama.com") ? OLLAMA_CLOUD : name);
    }

    private static boolean own(String host) {
        if (OWN_NAME.matcher(host).matches()) {
            return true;
        }
        try {
            return Arrays.stream(InetAddress.getAllByName(host)).allMatch(DefaultAiPlace::own);
        } catch (UnknownHostException e) {
            return false;
        }
    }

    private static boolean own(InetAddress address) {
        return address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                // fc00::/7, the private addresses of IPv6
                || address instanceof Inet6Address && (address.getAddress()[0] & 0xfe) == 0xfc;
    }
}

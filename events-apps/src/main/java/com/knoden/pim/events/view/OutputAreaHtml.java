package com.knoden.pim.events.view;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Shared helpers for a module's own {@code *ViewRenderer} - a hand-built HTML/CSS fragment sent
 * to the output area (JavaFxUiService#put/replaceViewContent -&gt; ModernHudView), which loads it
 * raw into a WebView with no sanitization downstream. Extracted after the same two snippets
 * ({@link #escape} verbatim, {@code window.pim.action(...)} construction in spirit) turned up
 * independently in {@code CalendarViewRenderer}, {@code MailViewRenderer}, and journal's
 * Facilitator/Obra session-card renderers - a real, already-repeated pattern, not a speculative
 * one. Lives in {@code events} (a shared-kernel module every peer domain already depends on
 * directly, per this repo's own CLAUDE.md) rather than in any one of those domain modules.
 *
 * <p>Each renderer stays a plain static-method utility class producing a {@code String} - this
 * is a shared toolbox for that shape, not a common base type to implement or extend.
 */
public final class OutputAreaHtml {

    private OutputAreaHtml() {}

    /**
     * Manual HTML-escaping - there is no sanitization anywhere downstream, so an unescaped
     * domain-data string would either break the fragment's own markup or let arbitrary HTML/script
     * ride in through a user-entered field (a title, a name, a note, ...).
     */
    public static String escape(String raw) {
        if (raw == null) return "";
        return raw
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    /**
     * Wraps a command string as the {@code onclick} body that re-enters PIM via the
     * {@code window.pim} JS bridge (see ModernHudView's {@code PimJsBridge}), e.g.
     * {@code onclick="}{@link #action(String) action}{@code ("/show day " + date)}{@code "}.
     * {@code command} must be a literal this renderer built itself (a date, an id, a fixed
     * keyword) - <b>never</b> raw user/domain text - since it is placed inside a single-quoted JS
     * string inside a double-quoted HTML attribute with no escaping of its own; a value that isn't
     * one of this renderer's own literals belongs in {@link #escape}-ed visible content instead,
     * not here.
     */
    public static String action(String command) {
        return "window.pim.action('" + command + "'); return false;";
    }

    /**
     * Safely embeds arbitrary (possibly untrusted) domain text as one token inside an {@link
     * #action} command - {@code action}'s own contract requires a literal the renderer built
     * itself, since the raw command string lands inside a single-quoted JS string with no escaping
     * of its own; URL-safe base64 has no {@code '}/{@code "}/whitespace in its output regardless of
     * what the original text contained, so {@code "/open-link " + encodeId(untrustedUrl)} is always
     * safe to pass to {@link #action} even when {@code untrustedUrl} isn't. Decode with {@link
     * #decodeId}. Mirrors the identical (independently duplicated) helper already in {@code
     * comm.rss.FeedViewRenderer} and {@code comm.im.ImViewRenderer} - those stay as they are (peer
     * comm.* submodules deliberately don't share code directly, per this repo's own CLAUDE.md), but
     * a new use with no existing peer-local renderer to live in reaches for this shared copy
     * instead of a third independent duplicate.
     */
    public static String encodeId(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    public static String decodeId(String id) {
        return new String(Base64.getUrlDecoder().decode(id), StandardCharsets.UTF_8);
    }
}

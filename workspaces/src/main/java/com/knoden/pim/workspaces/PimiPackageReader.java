package com.knoden.pim.workspaces;

import org.apache.commons.logging.LogFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads identity and optional render-rules content out of a {@code .pimi} package. A {@code
 * .pimi} is a plain jar - the precompiled schemas, command routes, and skills an AISL compile
 * produces from a pimi author's {@code .aisl} source, together with any hand-written support code,
 * all compiled into one classpath entry (the same way this codebase already merges AISL-generated
 * and hand-written sources into a single compilation output today, e.g.
 * ai-core's {@code generateAislDtos}) - plus, at its root:
 * <ul>
 *     <li>{@code pimi.properties} - {@code id}, {@code name}, {@code version}, and the optional
 *     self-description fields {@code type}/{@code subtype}/{@code description}/{@code color} the
 *     workspace builder picker and nav bar read (see {@link PimiDescriptor}'s own Javadoc) - all
 *     blank if absent, not an error, since they postdate the original three required fields; and
 *     the optional {@code core-min}/{@code core-max}, the pim-core versions it runs on, and
 *     {@code apps-min}/{@code apps-max}, the PIM apps versions ({@link PimAppsVersion}), all
 *     {@link PimiVersions} bounds read by {@link #ranges}</li>
 *     <li>{@code render-rules.json} / {@code render-rules.css} (optional) - not consumed by
 *     anything yet, read into {@link PimiDescriptor} for a future UI renderer</li>
 * </ul>
 * It reads the verified copy {@link TrustedPimiStager} made, the same file that then goes on the
 * class path (see {@link WorkspaceClasspathEnvironmentPostProcessor}); these root-level resources
 * are small text files read straight into memory.
 */
public class PimiPackageReader {

    private static final String PROPERTIES_ENTRY = "pimi.properties";
    private static final String RENDER_RULES_JSON_ENTRY = "render-rules.json";
    private static final String RENDER_RULES_CSS_ENTRY = "render-rules.css";

    /** {@code color} is spliced verbatim into the shell's WebView HTML template (see
     * pim-ui's ContextColors/ModernHudView) and a JavaFX inline style - both contexts where anything other
     * than a plain hex triplet is a real injection vector (a pimi setting
     * {@code color=red}&lt;/style&gt;&lt;script&gt;...} could break out of the template's
     * {@code <style>} block into the same WebView the {@code window.pim} command bridge runs in).
     * Validated here, the single point every {@code color} value passes through, rather than at
     * each of its several consumers. */
    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");

    private final PimiLog log;

    public PimiPackageReader() {
        this(new PimiLog(LogFactory.getLog(PimiPackageReader.class)));
    }

    PimiPackageReader(PimiLog log) {
        this.log = log;
    }

    public Optional<PimiDescriptor> read(Path pimiPath) {
        try (ZipFile zip = new ZipFile(pimiPath.toFile())) {
            String bundleName = stripExtension(pimiPath.getFileName().toString());
            Identity identity = readIdentity(zip, pimiPath, bundleName);
            String renderRulesJson = readIfPresent(zip, RENDER_RULES_JSON_ENTRY);
            String renderRulesCss = readIfPresent(zip, RENDER_RULES_CSS_ENTRY);

            return Optional.of(new PimiDescriptor(identity.id(), identity.name(), identity.version(),
                    identity.type(), identity.subtype(), identity.description(), identity.color(),
                    pimiPath, renderRulesJson, renderRulesCss));
        } catch (IOException e) {
            log.warn("[pimi] Could not read {} - skipping.", pimiPath.getFileName(), e);
            return Optional.empty();
        }
    }

    /**
     * Versions a package says it runs on; blank bounds are open. {@code min} and {@code max} are as
     * written, so {@link #valid()} must be checked before they're compared.
     */
    public record VersionRange(String min, String max) {

        public static final VersionRange ANY = new VersionRange("", "");

        public VersionRange {
            min = min == null ? "" : min.strip();
            max = max == null ? "" : max.strip();
        }

        /** True if both bounds are blank or valid ({@link PimiVersions#isBound}). */
        public boolean valid() {
            return PimiVersions.isBound(min) && PimiVersions.isBound(max);
        }
    }

    /**
     * The pim-core versions ({@code core-min}/{@code core-max}) and PIM apps versions
     * ({@code apps-min}/{@code apps-max}) a package says it runs on; each open if not declared.
     */
    public record Ranges(VersionRange core, VersionRange apps) {

        public static final Ranges ANY = new Ranges(VersionRange.ANY, VersionRange.ANY);

        /** True if every bound is blank or valid. */
        public boolean valid() {
            return core.valid() && apps.valid();
        }

        /**
         * Why a build with these ranges doesn't run on {@code coreVersion} (empty: a development
         * build) and {@code appsVersion}, in the words the person sees after its name ("needs a
         * newer PIM"); empty if it runs there. The pim-core range is checked first.
         */
        public Optional<String> whyNotOn(Optional<String> coreVersion, PimAppsVersion appsVersion) {
            if (!valid()) {
                return Optional.of(UNREADABLE);
            }
            if (!PimCoreVersion.runs(coreVersion, core.min(), core.max())) {
                return Optional.of(coreVersion.filter(version -> !PimiVersions.meetsMin(version, core.min())).isPresent()
                        ? NEEDS_NEWER : MADE_FOR_OLDER);
            }
            if (!appsVersion.runs(apps.min(), apps.max())) {
                return Optional.of(!appsVersion.shipped() ? NEEDS_APPS
                        : appsVersion.release().filter(version -> !PimiVersions.meetsMin(version, apps.min())).isPresent()
                        ? NEEDS_NEWER : MADE_FOR_OLDER);
            }
            return Optional.empty();
        }
    }

    /** {@link Ranges#whyNotOn}'s reasons. */
    public static final String NEEDS_NEWER = "needs a newer PIM";
    public static final String MADE_FOR_OLDER = "was made for an older PIM";
    public static final String NEEDS_APPS = "needs apps this edition of PIM doesn't include";
    public static final String UNREADABLE = "says the PIM versions it runs on in a way that can't be read";

    /** The package's version ranges; open if it declares none. */
    public Ranges ranges(Path pimiPath) throws IOException {
        try (ZipFile zip = new ZipFile(pimiPath.toFile())) {
            ZipEntry entry = zip.getEntry(PROPERTIES_ENTRY);
            if (entry == null) {
                return Ranges.ANY;
            }
            Properties properties = new Properties();
            try (InputStream in = zip.getInputStream(entry)) {
                properties.load(in);
            }
            return new Ranges(range(properties, "core"), range(properties, "apps"));
        }
    }

    private static VersionRange range(Properties properties, String prefix) {
        return new VersionRange(properties.getProperty(prefix + "-min", "").strip(),
                properties.getProperty(prefix + "-max", "").strip());
    }

    private record Identity(String id, String name, String version, String type, String subtype,
                             String description, String color) {}

    private Identity readIdentity(ZipFile zip, Path pimiPath, String fallbackId) throws IOException {
        ZipEntry entry = zip.getEntry(PROPERTIES_ENTRY);
        if (entry == null) {
            log.warn("[pimi] {} has no {} - it will still be loaded, but won't be named in "
                    + "startup narration.", pimiPath.getFileName(), PROPERTIES_ENTRY);
            return new Identity(fallbackId, fallbackId, "unknown", "", "", "", "");
        }

        Properties properties = new Properties();
        try (InputStream in = zip.getInputStream(entry)) {
            properties.load(in);
        }

        String id = properties.getProperty("id");
        String name = properties.getProperty("name");
        String version = properties.getProperty("version", "unknown");
        String type = properties.getProperty("type", "");
        String subtype = properties.getProperty("subtype", "");
        String description = properties.getProperty("description", "");
        String color = sanitizeColor(properties.getProperty("color", ""), pimiPath);
        if (id == null || id.isBlank() || name == null || name.isBlank()) {
            log.warn("[pimi] {} has an incomplete {} (needs id and name) - it will still be "
                    + "loaded, but won't be named in startup narration.", pimiPath.getFileName(), PROPERTIES_ENTRY);
            return new Identity(fallbackId, fallbackId, "unknown", type, subtype, description, color);
        }
        return new Identity(id, name, version, type, subtype, description, color);
    }

    /** Blank passes through as-is (no color declared, not an error). Anything non-blank that isn't
     * a plain {@code #rrggbb} hex triplet is dropped to blank with a warning - same "tolerated,
     * not fatal" treatment as a missing/incomplete field elsewhere in this reader, since a bad
     * value shouldn't stop the pimi from loading, just fall back to {@code ContextColors}' default. */
    private String sanitizeColor(String color, Path pimiPath) {
        if (color == null || color.isBlank()) {
            return "";
        }
        if (!HEX_COLOR.matcher(color.strip()).matches()) {
            log.warn("[pimi] {} declared an invalid color '{}' (expected #rrggbb) - ignoring it.",
                    pimiPath.getFileName(), color);
            return "";
        }
        return color.strip();
    }

    private String readIfPresent(ZipFile zip, String entryName) throws IOException {
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null) {
            return null;
        }
        try (InputStream in = zip.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }
}

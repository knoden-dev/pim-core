package com.knoden.pim.workspaces.catalog;

import com.knoden.pim.workspaces.PimAppsVersion;
import com.knoden.pim.workspaces.PimCoreVersion;
import com.knoden.pim.workspaces.PimiPackageReader;
import com.knoden.pim.workspaces.PimiVersions;
import com.knoden.pim.workspaces.WorkspaceManifest;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The pimis a publisher offers, each with the SHA-256 of the one build it vouches for. Only
 * {@link PimiCatalogVerifier} makes one, after the publisher's signature over the exact bytes has
 * checked out, so holding a {@code PimiCatalog} means its hashes can be trusted.
 * <p>
 * The format is a UTF-8 properties file:
 * <pre>
 * catalog.format=1
 * catalog.sequence=7
 * pimi.diary.name=Diary
 * pimi.diary.version=1.4.0
 * pimi.diary.sha256=&lt;64 hex digits&gt;
 * pimi.diary.file=diary-1.4.0.pimi
 * pimi.diary.type=Journal
 * pimi.diary.subtype=Personal Reflection
 * pimi.diary.description=A private daily journal
 * pimi.diary.core-min=0.51.0
 * pimi.diary.core-max=0.99.0
 * pimi.diary.apps-min=0.43.0
 * pimi.diary.publisher=Knoden
 * pimi.diary.licence=free
 * pimi.diary.released=2026-11-30
 * pimi.diary.keywords=journal, feelings, gratitude, my day
 * pimi.diary.important-since=1.4.0
 * pimi.diary.important-note=Entries can be locked with a passcode
 * workspace.household.name=Household
 * workspace.household.description=Money, dates and people at home
 * workspace.household.pimis=finance, calendar, contacts
 * edition.desktop.version=0.93.0
 * edition.desktop.note=A security fix for the network library
 * edition.desktop.download=https://gitlab.com/knoden/pim-desktop/-/releases/permalink/latest
 * </pre>
 * {@code name}, {@code version}, {@code sha256} and {@code file} are required for every pimi; the
 * rest may be absent (blank). {@code version}, the {@code core-min}/{@code core-max} pim-core
 * versions the build runs on and the {@code apps-min}/{@code apps-max} PIM apps versions
 * ({@link PimAppsVersion}) follow {@link PimiVersions}. {@code file} says where the edition fetches the package from: the
 * kernel never downloads anything. {@code catalog.sequence} rises with every catalog a publisher
 * signs, so an older signed catalog can't be replayed over a newer one ({@link PimiCatalogStore}).
 * {@code keywords} are the words people use for what the pimi is for ("money, spending, budget"),
 * comma-separated, which its description may not say; {@link PimiFinder} matches a need against
 * them. {@code important-since} marks the update worth telling people about: anyone on an older
 * version than it is told when this build is offered; everyone else finds the update on the Apps
 * page without being told. It is a version no newer than {@code version}; {@code important-note}
 * says in one line what the update brings. {@code licence} is {@code paid} for a pimi sold under a
 * licence ({@link PimiLicence}), {@code free} or blank otherwise; {@code released} is the date this
 * build was released (YYYY-MM-DD), which a paid pimi must have: the installer compares it with the
 * licence's {@code updates-until} ({@link PimiInstaller}). Both come from the signed catalog, so no
 * one can change them on their own computer. A {@code workspace.<id>} is a starter workspace: a named set of the catalog's pimis that a
 * new person can begin with, every one of them offered in the same catalog. A starter listing more
 * pimis than a workspace holds ({@link WorkspaceManifest#MAX_PIMIS}) isn't offered: an older
 * catalog could have one, and refusing the whole signed catalog for it would cost every update.
 * An {@code edition.<id>} is the newest release of a PIM edition ({@code desktop},
 * {@code multiuser}), so an edition can tell its people a newer one is out ({@link Edition}):
 * {@code version} is required, {@code note} says in one line what it brings, {@code download} is
 * an {@code https} page to get it from.
 * Keys this version doesn't know are ignored, so later catalogs can add fields.
 */
public final class PimiCatalog {

    static final String FORMAT = "1";
    static final String PAID = "paid";
    private static final String FREE = "free";
    private static final Pattern PIMI_KEY = Pattern.compile("^pimi\\.([^.]+)\\.([a-z0-9-]+)$");
    private static final Pattern STARTER_KEY = Pattern.compile("^workspace\\.([^.]+)\\.([a-z0-9-]+)$");
    private static final Pattern EDITION_KEY = Pattern.compile("^edition\\.([^.]+)\\.([a-z0-9-]+)$");
    private static final Pattern VALID_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$");
    private static final Pattern SHA256_HEX = Pattern.compile("^[0-9a-fA-F]{64}$");

    /**
     * One pimi the catalog offers. {@code sha256} is lower-case hex; optional fields are blank,
     * never null. {@code version} is comparable ({@link PimiVersions}); {@code coreMin},
     * {@code coreMax}, {@code appsMin} and {@code appsMax} are blank or valid bounds, checked with
     * {@link #whyNotOn}. {@code keywords} are
     * lower-case, possibly empty. {@code importantSince} is blank or a version no newer than
     * {@code version}; see {@link #isImportantFor}.
     */
    public record Entry(String id, String name, String version, String sha256, String file, String type,
                        String subtype, String description, String coreMin, String coreMax, String publisher,
                        String licence, List<String> keywords, String importantSince, String importantNote,
                        String released, String appsMin, String appsMax) {

        public Entry {
            keywords = List.copyOf(keywords);
            importantSince = importantSince == null ? "" : importantSince;
            importantNote = importantNote == null ? "" : importantNote;
            released = released == null ? "" : released;
            appsMin = appsMin == null ? "" : appsMin;
            appsMax = appsMax == null ? "" : appsMax;
        }

        /** An entry with no PIM apps range: what catalogs before {@code apps-min} held. */
        public Entry(String id, String name, String version, String sha256, String file, String type,
                     String subtype, String description, String coreMin, String coreMax, String publisher,
                     String licence, List<String> keywords, String importantSince, String importantNote,
                     String released) {
            this(id, name, version, sha256, file, type, subtype, description, coreMin, coreMax, publisher,
                    licence, keywords, importantSince, importantNote, released, "", "");
        }

        /** An entry with no release date: what catalogs before {@code released} held. */
        public Entry(String id, String name, String version, String sha256, String file, String type,
                     String subtype, String description, String coreMin, String coreMax, String publisher,
                     String licence, List<String> keywords, String importantSince, String importantNote) {
            this(id, name, version, sha256, file, type, subtype, description, coreMin, coreMax, publisher,
                    licence, keywords, importantSince, importantNote, "");
        }

        /** True if this pimi is sold under a licence: installing a build of it needs one ({@link PimiInstaller}). */
        public boolean isPaid() {
            return PAID.equalsIgnoreCase(licence);
        }

        /** The date this build was released; empty if the catalog doesn't say. */
        public Optional<LocalDate> releasedOn() {
            return released.isEmpty() ? Optional.empty() : Optional.of(LocalDate.parse(released));
        }

        /** An entry with no important update marked: what catalogs before {@code important-since} held. */
        public Entry(String id, String name, String version, String sha256, String file, String type,
                     String subtype, String description, String coreMin, String coreMax, String publisher,
                     String licence, List<String> keywords) {
            this(id, name, version, sha256, file, type, subtype, description, coreMin, coreMax, publisher,
                    licence, keywords, "", "", "");
        }

        /**
         * True if updating from {@code installed} to this build crosses the version the publisher
         * marked important: worth telling the person about, not only listing on the Apps page.
         */
        public boolean isImportantFor(String installed) {
            return !importantSince.isEmpty() && PimiVersions.isNewer(importantSince, installed);
        }

        /**
         * True if this build runs on {@code core}, a pim-core release (empty: a development build).
         * Checks only the pim-core range; {@link #whyNotOn} checks the PIM apps range too.
         */
        public boolean runsOn(Optional<String> core) {
            return PimCoreVersion.runs(core, coreMin, coreMax);
        }

        /** True if this build runs on the pim-core and the PIM apps this application runs on. */
        public boolean runsHere() {
            return whyNotOn(PimCoreVersion.current(), PimAppsVersion.current()).isEmpty();
        }

        /**
         * Why this build doesn't run on {@code core} and {@code apps}, in the words the person sees
         * after its name and version ("needs a newer PIM"); empty if it runs there.
         */
        public Optional<String> whyNotOn(Optional<String> core, PimAppsVersion apps) {
            return new PimiPackageReader.Ranges(new PimiPackageReader.VersionRange(coreMin, coreMax),
                    new PimiPackageReader.VersionRange(appsMin, appsMax)).whyNotOn(core, apps);
        }


        /** True if it needs a newer pim-core than {@code core}; false for a development build. */
        public boolean needsNewerCore(Optional<String> core) {
            return core.filter(version -> !PimiVersions.meetsMin(version, coreMin)).isPresent();
        }
    }

    /**
     * A starter workspace: a named set of the catalog's pimis, in the order the publisher listed
     * them. {@code description} may be blank.
     */
    public record Starter(String id, String name, String description, List<String> pimiIds) {

        public Starter {
            pimiIds = List.copyOf(pimiIds);
        }
    }

    /**
     * The newest release of a PIM edition. {@code note} is blank or one line; {@code download} is
     * blank or an {@code https} URI.
     */
    public record Edition(String id, String version, String note, String download) {

        /** True if this release is newer than {@code running}, the edition's own release version. */
        public boolean isNewerThan(String running) {
            return PimiVersions.isNewer(version, running);
        }
    }

    private final long sequence;
    private final Map<String, Entry> pimis;
    private final Map<String, Starter> starters;
    private final Map<String, Edition> editions;

    private PimiCatalog(long sequence, Map<String, Entry> pimis, Map<String, Starter> starters,
                        Map<String, Edition> editions) {
        this.sequence = sequence;
        this.pimis = Collections.unmodifiableMap(pimis);
        this.starters = Collections.unmodifiableMap(starters);
        this.editions = Collections.unmodifiableMap(editions);
    }

    public long sequence() {
        return sequence;
    }

    /** Every pimi offered, by id, in id order. */
    public Map<String, Entry> pimis() {
        return pimis;
    }

    public Optional<Entry> pimi(String id) {
        return Optional.ofNullable(pimis.get(id));
    }

    /** The starter workspaces offered, by id, in id order; empty if the catalog offers none. */
    public Map<String, Starter> starters() {
        return starters;
    }

    /** The newest release of edition {@code id} the catalog names, if it names one. */
    public Optional<Edition> edition(String id) {
        return Optional.ofNullable(editions.get(id));
    }

    /**
     * Reads catalog bytes whose signature has already been checked. Package-private: the verifier
     * is the only way in.
     *
     * @throws PimiCatalogException if the bytes aren't a valid catalog of this format
     */
    static PimiCatalog parse(byte[] bytes) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(utf8(bytes)));
        } catch (IOException | IllegalArgumentException e) {
            throw new PimiCatalogException("The catalog can't be read as a properties file", e);
        }
        if (!FORMAT.equals(properties.getProperty("catalog.format", "").strip())) {
            throw new PimiCatalogException("The catalog isn't format " + FORMAT);
        }
        long sequence = sequence(properties.getProperty("catalog.sequence", ""));

        TreeSet<String> ids = new TreeSet<>();
        TreeSet<String> starterIds = new TreeSet<>();
        TreeSet<String> editionIds = new TreeSet<>();
        for (String key : properties.stringPropertyNames()) {
            Matcher pimi = PIMI_KEY.matcher(key);
            Matcher starter = STARTER_KEY.matcher(key);
            Matcher edition = EDITION_KEY.matcher(key);
            if (pimi.matches()) {
                ids.add(pimi.group(1));
            } else if (starter.matches()) {
                starterIds.add(starter.group(1));
            } else if (edition.matches()) {
                editionIds.add(edition.group(1));
            } else if (key.startsWith("pimi.") || key.startsWith("workspace.") || key.startsWith("edition.")) {
                throw new PimiCatalogException("The catalog has a malformed key: " + key);
            }
        }
        Map<String, Entry> pimis = new LinkedHashMap<>();
        for (String id : ids) {
            pimis.put(id, entry(id, properties));
        }
        Map<String, Starter> starters = new LinkedHashMap<>();
        for (String id : starterIds) {
            Starter starter = starter(id, properties, pimis);
            if (starter.pimiIds().size() <= WorkspaceManifest.MAX_PIMIS) {
                starters.put(id, starter);
            }
        }
        Map<String, Edition> editions = new LinkedHashMap<>();
        for (String id : editionIds) {
            editions.put(id, edition(id, properties));
        }
        return new PimiCatalog(sequence, pimis, starters, editions);
    }

    private static Edition edition(String id, Properties properties) {
        if (!VALID_ID.matcher(id).matches()) {
            throw new PimiCatalogException("The catalog names an invalid edition id: " + id);
        }
        String prefix = "edition." + id + ".";
        String version = properties.getProperty(prefix + "version", "").strip();
        if (!PimiVersions.isVersion(version) || version.contains("-")) {
            throw new PimiCatalogException("The catalog's version for edition '" + id + "' isn't a release version: " + version);
        }
        String download = properties.getProperty(prefix + "download", "").strip();
        if (!download.isEmpty() && !isHttps(download)) {
            throw new PimiCatalogException("The catalog's download for edition '" + id + "' isn't an https address");
        }
        return new Edition(id, version, properties.getProperty(prefix + "note", "").strip(), download);
    }

    private static boolean isHttps(String address) {
        try {
            URI uri = new URI(address);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static Starter starter(String id, Properties properties, Map<String, Entry> pimis) {
        if (!VALID_ID.matcher(id).matches()) {
            throw new PimiCatalogException("The catalog offers an invalid workspace id: " + id);
        }
        String name = properties.getProperty("workspace." + id + ".name", "").strip();
        if (name.isEmpty()) {
            throw new PimiCatalogException("The catalog's workspace '" + id + "' has no name");
        }
        List<String> pimiIds = list(properties.getProperty("workspace." + id + ".pimis", "")).stream()
                .distinct().toList();
        if (pimiIds.isEmpty()) {
            throw new PimiCatalogException("The catalog's workspace '" + id + "' lists no pimis");
        }
        for (String pimiId : pimiIds) {
            if (!pimis.containsKey(pimiId)) {
                throw new PimiCatalogException("The catalog's workspace '" + id + "' lists '" + pimiId
                        + "', which the catalog doesn't offer");
            }
        }
        return new Starter(id, name, properties.getProperty("workspace." + id + ".description", "").strip(), pimiIds);
    }

    /** A comma-separated value, each item stripped, blanks dropped. */
    private static List<String> list(String value) {
        return Arrays.stream(value.split(",")).map(String::strip).filter(item -> !item.isEmpty()).toList();
    }

    private static Entry entry(String id, Properties properties) {
        if (!VALID_ID.matcher(id).matches()) {
            throw new PimiCatalogException("The catalog offers an invalid pimi id: " + id);
        }
        String sha256 = required(id, "sha256", properties);
        if (!SHA256_HEX.matcher(sha256).matches()) {
            throw new PimiCatalogException("The catalog's sha256 for '" + id + "' isn't a SHA-256 hex value");
        }
        String version = required(id, "version", properties);
        if (!PimiVersions.isVersion(version)) {
            throw new PimiCatalogException("The catalog's version for '" + id + "' isn't a version: " + version);
        }
        String importantSince = optional(id, "important-since", properties);
        if (!importantSince.isEmpty()
                && (!PimiVersions.isVersion(importantSince) || PimiVersions.isNewer(importantSince, version))) {
            throw new PimiCatalogException("The catalog's important-since for '" + id
                    + "' isn't a version no newer than " + version + ": " + importantSince);
        }
        String licence = optional(id, "licence", properties);
        if (!licence.isEmpty() && !PAID.equalsIgnoreCase(licence) && !FREE.equalsIgnoreCase(licence)) {
            // A typo must not turn a paid pimi into a free one.
            throw new PimiCatalogException("The catalog's licence for '" + id + "' is neither paid nor free: " + licence);
        }
        String released = optional(id, "released", properties);
        if (!released.isEmpty()) {
            try {
                LocalDate.parse(released);
            } catch (DateTimeParseException e) {
                throw new PimiCatalogException("The catalog's released for '" + id + "' isn't a date (YYYY-MM-DD): "
                        + released, e);
            }
        }
        for (String bound : new String[] {"core-min", "core-max", "apps-min", "apps-max"}) {
            if (!PimiVersions.isBound(optional(id, bound, properties))) {
                throw new PimiCatalogException("The catalog's " + bound + " for '" + id + "' isn't a version bound");
            }
        }
        return new Entry(id,
                required(id, "name", properties),
                version,
                sha256.toLowerCase(Locale.ROOT),
                required(id, "file", properties),
                optional(id, "type", properties),
                optional(id, "subtype", properties),
                optional(id, "description", properties),
                optional(id, "core-min", properties),
                optional(id, "core-max", properties),
                optional(id, "publisher", properties),
                licence,
                list(optional(id, "keywords", properties).toLowerCase(Locale.ROOT)),
                importantSince,
                optional(id, "important-note", properties),
                released,
                optional(id, "apps-min", properties),
                optional(id, "apps-max", properties));
    }

    private static String required(String id, String field, Properties properties) {
        String value = optional(id, field, properties);
        if (value.isEmpty()) {
            throw new PimiCatalogException("The catalog's entry for '" + id + "' has no " + field);
        }
        return value;
    }

    private static String optional(String id, String field, Properties properties) {
        return properties.getProperty("pimi." + id + "." + field, "").strip();
    }

    private static long sequence(String value) {
        try {
            long sequence = Long.parseLong(value.strip());
            if (sequence < 1) {
                throw new PimiCatalogException("The catalog's sequence must be 1 or more");
            }
            return sequence;
        } catch (NumberFormatException e) {
            throw new PimiCatalogException("The catalog has no valid catalog.sequence", e);
        }
    }

    /** Strict UTF-8: a catalog with invalid bytes is refused rather than read with replacement characters. */
    private static String utf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new PimiCatalogException("The catalog isn't valid UTF-8", e);
        }
    }
}

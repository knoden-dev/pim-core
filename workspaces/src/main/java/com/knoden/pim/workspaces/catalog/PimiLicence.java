package com.knoden.pim.workspaces.catalog;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * A licence for paid pimis: who bought it, which pimis it covers, and until when its builds may be
 * installed. Only {@link PimiLicenceVerifier} makes one, after the licence key's signature over the
 * exact bytes has checked out.
 * <p>
 * The format is a UTF-8 properties file:
 * <pre>
 * licence.format=1
 * licence.id=6f1c2b0e-8f3a-4c1d-9b7e-2a5d4c3b1a09
 * licence.issued=2026-12-07
 * licensee.name=Example &amp; Partners LLP
 * licensee.contact=office@example.com
 * pimi=beta, alpha
 * updates-until=2027-12-07
 * seats=5
 * </pre>
 * {@code licensee.contact} and {@code seats} are optional; the rest is required. Builds of a listed
 * pimi released on or before {@code updates-until} install and keep working; a later build is
 * refused at install ({@link PimiInstaller}). Nothing checks the licence when a pimi loads or runs,
 * so a lapsed licence never switches anything off. {@code seats} is recorded and shown, never
 * enforced. Keys this version doesn't know are ignored, so later licences can add fields.
 *
 * @param seats 0 when the licence doesn't say
 */
public record PimiLicence(String id, LocalDate issued, String licenseeName, String licenseeContact,
                          List<String> pimiIds, LocalDate updatesUntil, int seats) {

    static final String FORMAT = "1";
    private static final Pattern VALID_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$");

    public PimiLicence {
        pimiIds = List.copyOf(pimiIds);
    }

    /** True if this licence lists {@code pimiId}. */
    public boolean covers(String pimiId) {
        return pimiIds.contains(pimiId);
    }

    /**
     * Reads licence bytes whose signature has already been checked. Package-private: the verifier
     * (and the signer, before signing) are the only ways in.
     *
     * @throws PimiLicenceException if the bytes aren't a valid licence of this format
     */
    static PimiLicence parse(byte[] bytes) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(utf8(bytes)));
        } catch (IOException | IllegalArgumentException e) {
            throw new PimiLicenceException("The licence can't be read as a properties file", e);
        }
        if (!FORMAT.equals(value(properties, "licence.format"))) {
            throw new PimiLicenceException("The licence isn't format " + FORMAT);
        }
        String id = required(properties, "licence.id");
        if (!VALID_ID.matcher(id).matches()) {
            throw new PimiLicenceException("The licence's id isn't valid: " + id);
        }
        List<String> pimiIds = Arrays.stream(required(properties, "pimi").split(","))
                .map(String::strip).filter(item -> !item.isEmpty()).distinct().toList();
        for (String pimiId : pimiIds) {
            if (!VALID_ID.matcher(pimiId).matches()) {
                throw new PimiLicenceException("The licence names an invalid pimi id: " + pimiId);
            }
        }
        if (pimiIds.isEmpty()) {
            throw new PimiLicenceException("The licence names no pimi");
        }
        return new PimiLicence(id,
                date(properties, "licence.issued"),
                required(properties, "licensee.name"),
                value(properties, "licensee.contact"),
                pimiIds,
                date(properties, "updates-until"),
                seats(value(properties, "seats")));
    }

    private static int seats(String value) {
        if (value.isEmpty()) {
            return 0;
        }
        try {
            int seats = Integer.parseInt(value);
            if (seats < 1) {
                throw new PimiLicenceException("The licence's seats must be 1 or more");
            }
            return seats;
        } catch (NumberFormatException e) {
            throw new PimiLicenceException("The licence's seats isn't a number: " + value, e);
        }
    }

    private static LocalDate date(Properties properties, String key) {
        String value = required(properties, key);
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new PimiLicenceException("The licence's " + key + " isn't a date (YYYY-MM-DD): " + value, e);
        }
    }

    private static String required(Properties properties, String key) {
        String value = value(properties, key);
        if (value.isEmpty()) {
            throw new PimiLicenceException("The licence has no " + key);
        }
        return value;
    }

    private static String value(Properties properties, String key) {
        return properties.getProperty(key, "").strip();
    }

    /** Strict UTF-8: a licence with invalid bytes is refused rather than read with replacement characters. */
    private static String utf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new PimiLicenceException("The licence isn't valid UTF-8", e);
        }
    }
}

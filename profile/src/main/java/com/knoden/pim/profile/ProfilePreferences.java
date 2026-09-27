package com.knoden.pim.profile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * The persisted list of known local profiles plus which one was last active, at
 * {@code ~/.pim/profiles.properties} (sibling to {@code ~/.pim/setup.properties}). Unlike
 * {@code DatabaseSetupPreferences}, this file existing does NOT skip the picker on later
 * launches - the picker always runs (see ProfileSelectionOrchestrator), it just pre-populates the
 * choices from here and defaults the highlighted selection to {@code activeProfileId}.
 * <p>
 * Plain {@link Properties}, matching the existing convention for small local sidecar files under
 * {@code ~/.pim/} (see {@code DatabaseSetupPreferences}, {@code OllamaLocationPreferences}).
 */
public record ProfilePreferences(List<Profile> profiles, String activeProfileId) {

    private static final int CURRENT_VERSION = 1;

    public static ProfilePreferences empty() {
        return new ProfilePreferences(List.of(), null);
    }

    public static Path defaultPath() {
        return Path.of(System.getProperty("user.home"), ".pim", "profiles.properties");
    }

    /** Returns a copy with {@code profile} added if new (by id) and set as the active one. */
    public ProfilePreferences withActiveProfile(Profile profile) {
        List<Profile> updated = new ArrayList<>(profiles.stream()
                .filter(p -> !p.id().equals(profile.id()))
                .toList());
        updated.add(profile);
        return new ProfilePreferences(updated, profile.id());
    }

    public static Optional<ProfilePreferences> readFrom(Path path) {
        if (!Files.isRegularFile(path)) {
            return Optional.empty();
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            p.load(in);
        } catch (IOException e) {
            return Optional.empty();
        }
        if (!String.valueOf(CURRENT_VERSION).equals(p.getProperty("pim.profile.version"))) {
            return Optional.empty();
        }
        try {
            int count = Integer.parseInt(p.getProperty("pim.profile.count", "0"));
            List<Profile> profiles = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                String id = p.getProperty("pim.profile." + i + ".id");
                String name = p.getProperty("pim.profile." + i + ".name");
                if (id != null && name != null) {
                    profiles.add(new Profile(id, name));
                }
            }
            String activeProfileId = p.getProperty("pim.profile.active");
            return Optional.of(new ProfilePreferences(profiles, activeProfileId));
        } catch (NumberFormatException e) {
            // A hand-edited or corrupted pim.profile.count shouldn't crash the picker (which runs
            // before Spring even starts here - see this class's own Javadoc) - degrade the same
            // way a missing/unreadable file already does, rather than throwing (a real gap found
            // by code review, 2026-09-04).
            return Optional.empty();
        }
    }

    public void writeTo(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Properties p = new Properties();
        p.setProperty("pim.profile.version", String.valueOf(CURRENT_VERSION));
        p.setProperty("pim.profile.count", String.valueOf(profiles.size()));
        if (activeProfileId != null) {
            p.setProperty("pim.profile.active", activeProfileId);
        }
        for (int i = 0; i < profiles.size(); i++) {
            p.setProperty("pim.profile." + i + ".id", profiles.get(i).id());
            p.setProperty("pim.profile." + i + ".name", profiles.get(i).displayName());
        }

        Path tmp = Files.createTempFile(path.getParent(), "profiles", ".properties.tmp");
        try (OutputStream out = Files.newOutputStream(tmp)) {
            p.store(out, "PIM local profiles - who is currently using this install");
        }
        Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    @Override
    public String toString() {
        return "ProfilePreferences{profiles=" + profiles.stream().map(Profile::id).collect(Collectors.joining(","))
                + ", activeProfileId=" + activeProfileId + "}";
    }
}

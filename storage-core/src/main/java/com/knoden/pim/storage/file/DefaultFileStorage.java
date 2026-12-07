package com.knoden.pim.storage.file;

import com.knoden.pim.storage.space.ClosedSpaceWriteGuard;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import com.knoden.pim.profile.CurrentProfile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Files in the folder {@code pim.storage.files.dir} names. There is no default folder: an
 * installation that sets none keeps no files, and every file request is refused with a reason,
 * so a server never writes into its service account's home folder by accident.
 * {@code pim.storage.files.max-bytes} caps one file (default 50 MB).
 */
@Service
public class DefaultFileStorage extends BaseFileStorage {

    /** Without the database: no space can be closed, so no write is refused for one. */
    public DefaultFileStorage(String dir, long maxBytes, CurrentProfile currentProfile) {
        super(dir.isBlank() ? Optional.empty() : Optional.of(Path.of(dir)), maxBytes, currentProfile);
    }

    /** A closed space's files are read-only, as its rows are ({@link ClosedSpaceWriteGuard}). */
    @Autowired
    public DefaultFileStorage(@Value("${pim.storage.files.dir:}") String dir,
                              @Value("${pim.storage.files.max-bytes:52428800}") long maxBytes,
                              CurrentProfile currentProfile, ObjectProvider<JdbcTemplate> jdbc) {
        super(dir.isBlank() ? Optional.empty() : Optional.of(Path.of(dir)), maxBytes, currentProfile,
                new ClosedSpaceWriteGuard(jdbc)::checkActiveSpace);
    }
}

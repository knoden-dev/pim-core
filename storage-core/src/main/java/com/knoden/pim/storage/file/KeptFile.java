package com.knoden.pim.storage.file;

/**
 * A file {@link FileStorage#keep} kept: once per content, named by its SHA-256.
 *
 * @param path      relative to the app's files, e.g. {@code uploads/<sha256>.pdf}
 * @param sha256    the content's SHA-256, lower-case hex
 * @param size      its size in bytes
 * @param location  where it is on this machine (see {@link FileStorage#locate})
 * @param shownName the name it is shown under (unique in its folder), or null if none could be kept
 */
public record KeptFile(String path, String sha256, long size, String location, String shownName) {}

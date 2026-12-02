package com.knoden.pim.storage.portable;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The rows' format, shared by {@link TenantRowExporter} and {@link TenantRowImporter}. */
final class PortableRows {

    static final int FORMAT = 1;
    static final String TABLES = "tables.json";
    static final String ROWS_SUFFIX = ".jsonl";
    /** A file location written relative to the person's storage folder. */
    static final String IN_STORAGE = "pim-storage:";

    private PortableRows() {
    }

    static ObjectMapper mapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
    }

    static void writeTables(ObjectMapper mapper, Path folder, Map<String, Integer> counts) throws IOException {
        ObjectNode root = mapper.createObjectNode();
        root.put("format", FORMAT);
        ObjectNode tables = root.putObject("tables");
        counts.forEach((name, count) -> tables.putObject(name).put("rows", count));
        mapper.writerWithDefaultPrettyPrinter().writeValue(folder.resolve(TABLES).toFile(), root);
    }

    /** The tables listed in {@code folder}'s {@code tables.json} with their row counts. */
    static Map<String, Integer> readTables(ObjectMapper mapper, Path folder) throws IOException {
        Path file = folder.resolve(TABLES);
        if (!Files.isRegularFile(file)) {
            throw new ImportRefused("This file has no data in it that PIM can read.");
        }
        JsonNode root = mapper.readTree(file.toFile());
        if (root == null || !root.path("format").isInt()) {
            throw new ImportRefused("This file has no data in it that PIM can read.");
        }
        if (root.path("format").asInt() > FORMAT) {
            throw new ImportRefused("This file comes from a newer PIM. Update this PIM first.");
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        root.path("tables").properties().forEach(entry -> counts.put(entry.getKey(), entry.getValue().path("rows").asInt()));
        return counts;
    }

    static String portableLocation(String location, Optional<Path> ownerFolder) {
        if (ownerFolder.isEmpty()) {
            return location;
        }
        Path path;
        try {
            path = Path.of(location).normalize();
        } catch (RuntimeException e) {
            return location;
        }
        Path owner = ownerFolder.get().normalize();
        if (!path.isAbsolute() || !path.startsWith(owner) || path.equals(owner)) {
            return location;
        }
        List<String> parts = new ArrayList<>();
        owner.relativize(path).forEach(part -> parts.add(part.toString()));
        return IN_STORAGE + String.join("/", parts);
    }

    /** The location on this PIM, or empty when a relative one would leave the storage folder. */
    static Optional<String> localLocation(String portable, Optional<Path> ownerFolder) {
        if (!portable.startsWith(IN_STORAGE)) {
            return Optional.of(portable);
        }
        if (ownerFolder.isEmpty()) {
            return Optional.empty();
        }
        Path owner = ownerFolder.get().normalize();
        Path path = owner;
        for (String segment : portable.substring(IN_STORAGE.length()).split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || segment.contains("\\")) {
                return Optional.empty();
            }
            path = path.resolve(segment);
        }
        path = path.normalize();
        return path.startsWith(owner) && !path.equals(owner) ? Optional.of(path.toString()) : Optional.empty();
    }
}

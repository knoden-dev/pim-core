package com.knoden.pim.workspaces;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class PimiPackageReaderTest {

    private final PimiPackageReader reader = new PimiPackageReader();

    private Path pimiWithProperties(Path tempDir, String properties) throws IOException {
        Path path = tempDir.resolve("test.pimi");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
            zip.putNextEntry(new ZipEntry("pimi.properties"));
            zip.write(properties.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return path;
    }

    @Test
    void validHexColor_isCarriedThrough(@TempDir Path tempDir) throws IOException {
        Path pimi = pimiWithProperties(tempDir, "id=mail\nname=Mail\nversion=1.0.0\ncolor=#e08646\n");

        Optional<PimiDescriptor> descriptor = reader.read(pimi);

        assertThat(descriptor).isPresent();
        assertThat(descriptor.get().color()).isEqualTo("#e08646");
    }

    @Test
    void missingColor_isBlankNotAnError(@TempDir Path tempDir) throws IOException {
        Path pimi = pimiWithProperties(tempDir, "id=mail\nname=Mail\nversion=1.0.0\n");

        Optional<PimiDescriptor> descriptor = reader.read(pimi);

        assertThat(descriptor).isPresent();
        assertThat(descriptor.get().color()).isEmpty();
    }

    // Regression guard for a real vulnerability: color is spliced verbatim into the shell's
    // WebView HTML template and a JavaFX inline style downstream (see ContextColors/
    // ModernHudView), so a pimi declaring anything other than a plain #rrggbb hex triplet must
    // never reach a caller - this is the single point every color value passes through.
    @Test
    void malformedColor_isDroppedNotCarriedThrough(@TempDir Path tempDir) throws IOException {
        Path pimi = pimiWithProperties(tempDir,
                "id=mail\nname=Mail\nversion=1.0.0\ncolor=red}</style><script>alert(1)</script>\n");

        Optional<PimiDescriptor> descriptor = reader.read(pimi);

        assertThat(descriptor).isPresent();
        assertThat(descriptor.get().color()).isEmpty();
    }

    @Test
    void colorWithSurroundingWhitespace_isTrimmed(@TempDir Path tempDir) throws IOException {
        Path pimi = pimiWithProperties(tempDir, "id=mail\nname=Mail\nversion=1.0.0\ncolor= #e08646 \n");

        Optional<PimiDescriptor> descriptor = reader.read(pimi);

        assertThat(descriptor).isPresent();
        assertThat(descriptor.get().color()).isEqualTo("#e08646");
    }
}

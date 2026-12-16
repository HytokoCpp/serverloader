package io.serverloader.meta.mojang;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class MojangManifestTest {

    static String fixture(String name) throws IOException {
        try (InputStream in = MojangManifestTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void parsesManifestAndKeepsOrder() throws IOException {
        MojangManifest manifest = MojangManifest.parse(fixture("mojang-manifest.json"));

        assertEquals("26.4", manifest.latestRelease());
        assertEquals("26.4.1-rc-3", manifest.latestSnapshot());
        List<String> releases = manifest.releases().stream().map(MojangManifest.Version::id).toList();
        assertTrue(releases.contains("1.21.11"));
        assertTrue(releases.contains("1.20.6"));
        assertEquals(5, manifest.versions().size());
    }

    @Test
    void findsReleaseAndReportsMissing() throws IOException {
        MojangManifest manifest = MojangManifest.parse(fixture("mojang-manifest.json"));

        MojangManifest.Version version = manifest.findRelease("1.21.11");
        assertTrue(version.url().endsWith("1.21.11.json"));
        assertTrue(version.isRelease());

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> manifest.findRelease("1.0.0"));
        assertTrue(error.getMessage().contains("1.21.11"), "в подсказке должны быть доступные версии");
    }

    @Test
    void versionDetailHasServerJarAndJava() throws IOException {
        MojangVersionDetail detail = MojangVersionDetail.parse(fixture("mojang-version-1.21.11.json"));

        assertEquals("1.21.11", detail.id());
        assertTrue(detail.serverUrl().endsWith(".jar"));
        assertEquals(40, detail.serverSha1().length());
        assertEquals(21, detail.javaMajor());
        assertTrue(detail.serverSize() > 0);
    }
}

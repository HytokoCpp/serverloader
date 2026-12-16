package io.serverloader.meta.fabric;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class FabricMetaTest {

    static String fixture(String name) throws IOException {
        try (InputStream in = FabricMetaTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void keepsOnlyStableGameVersions() throws IOException {
        List<String> versions = FabricMeta.parseGameVersions(fixture("fabric-game-versions.json"));

        assertFalse(versions.isEmpty());
        assertFalse(versions.stream().anyMatch(version -> version.contains("rc")));
        assertTrue(versions.contains("26.4"));
    }

    @Test
    void readsLoaderVersions() throws IOException {
        List<String> loaders = FabricMeta.parseLoaderVersions(fixture("fabric-loaders-1.21.11.json"));

        assertFalse(loaders.isEmpty());
        assertTrue(loaders.getFirst().matches("\\d+\\.\\d+.*"));
    }

    @Test
    void quiltLoadersPreferStableThenNewest() throws IOException {
        List<String> loaders = FabricMeta.parseLoaderVersions(fixture("quilt-loaders-26.3.json"));

        assertEquals("0.30.2", loaders.getFirst(), "стабильный 0.30.2 должен быть раньше beta");
        assertEquals("0.20.0-beta.9", loaders.getLast(), "старые beta-загрузчики уходят в конец");
        assertTrue(loaders.indexOf("0.24.0") < loaders.indexOf("0.20.0-beta.9"));
        assertEquals(4, loaders.indexOf("0.20.0-beta.9"), "все три стабильных — до любой beta");
    }

    @Test
    void readsQuiltGameVersions() throws IOException {
        List<String> versions = FabricMeta.parseGameVersions(fixture("quilt-game-versions.json"));

        assertTrue(versions.contains("26.3"));
        assertFalse(versions.stream().anyMatch(version -> version.contains("snapshot") || version.contains("pre")));
    }

    @Test
    void readsLegacyFabricMeta() throws IOException {
        List<String> games = FabricMeta.parseGameVersions(fixture("legacyfabric-game-versions.json"));
        List<String> loaders = FabricMeta.parseLoaderVersions(fixture("legacyfabric-loaders-1.13.2.json"));

        assertEquals("1.13.2", games.getFirst());
        assertTrue(games.contains("1.12.2"));
        assertEquals("0.20.1", loaders.getFirst());
    }

    @Test
    void readsInstallerVersionFromMavenMetadata() throws IOException {
        assertEquals("1.1.2", FabricMeta.parseInstallerVersion(fixture("fabric-installer-metadata.xml")));
    }

    @Test
    void fallsBackToLastVersionTag() {
        String xml = "<metadata><versioning><versions><version>1.0.0</version></versions></versioning></metadata>";
        assertEquals("1.0.0", FabricMeta.parseInstallerVersion(xml));
    }
}

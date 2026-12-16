package io.serverloader.meta.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.meta.CoreDefinition;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ForgeInstallerSourceTest {

    static String fixture(String name) throws IOException {
        try (InputStream in = ForgeInstallerSourceTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void promotionsGiveMinecraftVersionsAndForgeBuilds() throws IOException {
        Map<String, String> promos = ForgeInstallerSource.parsePromotions(fixture("forge-promotions.json"));

        assertEquals("67.0.6", promos.get("26.4-latest"));
        List<String> versions = ForgeInstallerSource.forgeMinecraftVersions(promos);
        assertTrue(versions.contains("26.4"));
        assertTrue(versions.contains("1.20.1"));
        assertFalse(versions.stream().anyMatch(version -> version.endsWith("-latest")));
        assertTrue(versions.stream().noneMatch(version -> version.endsWith("-recommended")));
    }

    @Test
    void forgeBuildsComeFromMavenMetadata() throws IOException {
        List<String> maven = ForgeInstallerSource.parseMavenVersions(fixture("forge-maven-metadata.xml"));
        Map<String, List<String>> grouped = ForgeInstallerSource.groupForgeVersions(maven);

        assertEquals(List.of("67.0.6", "67.0.5"), grouped.get("26.4"), "сборки от новых к старым");
        assertEquals(List.of("47.4.29"), grouped.get("1.20.1"));
        assertEquals("66.1.12", grouped.get("26.3").getFirst());
    }

    @Test
    void neoforgeVersionMapsToMinecraftVersion() {
        assertEquals("26.4", ForgeInstallerSource.minecraftVersionOf("26.4.0.34-beta"));
        assertEquals("26.4", ForgeInstallerSource.minecraftVersionOf("26.4.0.19-beta"));
        assertEquals("26.1.2", ForgeInstallerSource.minecraftVersionOf("26.1.2.130"));
        assertEquals("26.1", ForgeInstallerSource.minecraftVersionOf("26.1.0.0-alpha.1+snapshot-1"));
        assertEquals("1.21.4", ForgeInstallerSource.minecraftVersionOf("21.4.161"));
        assertEquals("1.21", ForgeInstallerSource.minecraftVersionOf("21.0.167"));
        assertEquals("1.20.4", ForgeInstallerSource.minecraftVersionOf("20.4.253"));
        assertNull(ForgeInstallerSource.minecraftVersionOf("0.25w14craftmine.3-beta"));
    }

    @Test
    void neoforgeBuildsAreGroupedByMinecraftVersion() throws IOException {
        List<String> versions = ForgeInstallerSource.parseMavenVersions(
                fixture("neoforge-maven-metadata.xml"));
        Map<String, List<String>> grouped = ForgeInstallerSource.groupNeoVersions(versions);

        assertEquals("26.4.0.34-beta", grouped.get("26.4").getFirst());
        assertEquals("26.4.0.33-beta", grouped.get("26.4").getLast());
        assertEquals("21.4.161", grouped.get("1.21.4").getFirst());
        assertEquals("26.1.2.130", grouped.get("26.1.2").getFirst());
        assertTrue(grouped.get("1.21.4").getFirst().compareTo(grouped.get("1.21.4").getLast()) >= 0);
        assertFalse(grouped.containsKey("0.25w14craftmine"));
    }

    @Test
    void catalogEntriesUseForgeInstallerSource() {
        var catalog = io.serverloader.meta.CoreCatalog.loadDefault();
        for (String id : List.of("forge", "neoforge")) {
            CoreDefinition core = catalog.require(id);
            assertEquals("forge-installer", core.sourceType().id());
            assertEquals("forge_installer", core.install().name().toLowerCase(java.util.Locale.ROOT));
            assertTrue(core.available(), id + " должно быть доступно");
            assertFalse(core.artifact().template().isBlank());
        }
    }
}

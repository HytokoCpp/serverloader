package io.serverloader.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class HangarClientTest {

    private String fixture(String name) throws IOException {
        try (InputStream in = HangarClientTest.class.getResourceAsStream("/fixtures/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void parsesSearchWithPlatforms() throws IOException {
        List<Hangar.Project> projects = HangarClient.parseSearch(fixture("hangar-search.json"));

        assertEquals(2, projects.size());
        Hangar.Project viaVersion = projects.get(0);
        assertEquals("ViaVersion", viaVersion.slug());
        assertEquals("ViaVersion", viaVersion.title());
        assertEquals(545766, viaVersion.downloads());
        assertEquals("misc", viaVersion.category());
        assertTrue(viaVersion.supports("PAPER"));
        assertTrue(viaVersion.supports("VELOCITY"));
        assertTrue(viaVersion.supports("WATERFALL"));
        assertFalse(viaVersion.supports("FABRIC"));
        assertTrue(viaVersion.platforms().get("PAPER").contains("26.2"));
    }

    @Test
    void parsesVersionsDownloadsAndGameVersions() throws IOException {
        List<Hangar.Version> versions = HangarClient.parseVersions(fixture("hangar-versions.json"));

        assertEquals(2, versions.size());
        Hangar.Version snapshot = versions.get(0);
        assertEquals("5.13.1-SNAPSHOT+1164", snapshot.name());
        assertEquals("Snapshot", snapshot.channel());
        assertTrue(snapshot.gameVersions("PAPER").contains("26.4"));
        assertEquals(List.of("3.4.0", "4.2.1"), snapshot.gameVersions("VELOCITY"));
        Hangar.Download download = snapshot.download("PAPER");
        assertEquals("ViaVersion-5.13.1-SNAPSHOT.jar", download.filename());
        assertEquals(6609443, download.size());
        assertEquals(64, download.sha256().length());
        assertTrue(download.url().contains("/PAPER/"));
        assertNull(snapshot.download("WATERFALL"));
        assertTrue(snapshot.dependencies().stream()
                .anyMatch(dependency -> dependency.name().equals("ViaBackwards")));
        assertFalse(snapshot.dependencies().stream().findFirst().orElseThrow().required());

        Hangar.Version release = versions.get(1);
        assertEquals("Release", release.channel());
        assertEquals("ViaVersion-5.12.3.jar", release.download("PAPER").filename());
    }

    @Test
    void toleratesNullOptionalObjects() {
        Hangar.Version version = HangarClient.parseVersion("""
                {"id": 1, "name": "1.0", "channel": null,
                 "downloads": {"PAPER": {"fileInfo": {"name": "a.jar", "sizeBytes": 1,
                     "sha256Hash": "ab"}, "downloadUrl": "https://example/a.jar"}},
                 "pluginDependencies": null, "platformDependencies": {"PAPER": ["26.2"]}}
                """);

        assertEquals("1.0", version.name());
        assertNull(version.channel());
        assertEquals("a.jar", version.download("PAPER").filename());
        assertTrue(version.dependencies().isEmpty());
    }

    @Test
    void parsesSingleVersionWithRequiredDependency() throws IOException {
        Hangar.Version version = HangarClient.parseVersion(fixture("hangar-version.json"));

        assertEquals("5.12.3", version.name());
        assertEquals("Release", version.channel());
        assertEquals("ViaVersion-5.12.3.jar", version.download("PAPER").filename());
        assertEquals("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                version.download("PAPER").sha256());
        assertEquals(1, version.dependencies().size());
        assertEquals("ViaBackwards", version.dependencies().get(0).name());
        assertTrue(version.dependencies().get(0).required());
        assertEquals(12, version.dependencies().get(0).projectId());
    }
}

package io.serverloader.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModrinthClientTest {

    private String fixture(String name) throws IOException {
        try (InputStream in = ModrinthClientTest.class.getResourceAsStream("/fixtures/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void parsesSearchHits() throws IOException {
        List<Modrinth.SearchHit> hits = ModrinthClient.parseSearch(fixture("modrinth-search.json"));

        assertEquals(2, hits.size());
        Modrinth.SearchHit luckPerms = hits.get(0);
        assertEquals("luckperms", luckPerms.slug());
        assertEquals("LuckPerms", luckPerms.title());
        assertEquals(3274667, luckPerms.downloads());
        assertEquals("required", luckPerms.serverSide());
        assertTrue(luckPerms.projectTypes().contains("plugin"));
        assertTrue(luckPerms.categories().contains("paper"));
        assertEquals(List.of("1.20.6", "1.21", "26.3", "26.4"), luckPerms.gameVersions());
    }

    @Test
    void parsesProjectAndServerSide() throws IOException {
        Modrinth.Project project = ModrinthClient.parseProject(fixture("modrinth-project.json"));

        assertEquals("Vebnzrzj", project.id());
        assertEquals("luckperms", project.slug());
        assertEquals("unsupported", project.clientSide());
        assertEquals("required", project.serverSide());
        assertFalse(project.clientOnly());
        assertTrue(project.loaders().contains("paper"));
    }

    @Test
    void parsesVersionsFilesAndDependencies() throws IOException {
        List<Modrinth.Version> versions = ModrinthClient.parseVersions(fixture("modrinth-versions.json"));

        assertEquals(2, versions.size());
        Modrinth.Version velocity = versions.get(0);
        assertEquals("v5.5.95-velocity", velocity.versionNumber());
        assertEquals("release", velocity.versionType());
        assertEquals(List.of("velocity"), velocity.loaders());
        assertEquals("LuckPerms-Velocity-5.5.95.jar", velocity.primaryFile().filename());
        assertEquals(1517564, velocity.primaryFile().size());
        assertTrue(velocity.primaryFile().sha512().length() > 64);

        Modrinth.Version bukkit = versions.get(1);
        assertTrue(bukkit.loaders().contains("paper"));
        assertEquals("P7dR8mSH", bukkit.dependencies().get(0).projectId());
        assertEquals("required", bukkit.dependencies().get(0).type());
    }
}

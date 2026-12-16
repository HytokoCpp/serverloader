package io.serverloader.meta.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.meta.CoreDefinition;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CatalogSourcesTest {

    static String fixture(String name) throws IOException {
        try (InputStream in = CatalogSourcesTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    // Mohist

    @Test
    void mohistBuildsAreNewestFirstWithSha256() throws IOException {
        List<MohistSource.Build> builds = MohistSource.parseBuilds(fixture("mohist-builds.json"));

        assertFalse(builds.isEmpty());
        assertTrue(builds.getFirst().id() > builds.getLast().id());
        assertEquals(64, builds.getFirst().sha256().length());
    }

    @Test
    void mohistEmptyBuildsAreNotAnErrorAnyMore() {
        assertTrue(MohistSource.parseBuilds("[]").isEmpty());
    }

    // Modrinth

    @Test
    void modrinthVersionsCarryFilesAndHashes() throws IOException {
        List<ModrinthSource.Version> versions = ModrinthSource.parseVersions(fixture("modrinth-cardboard.json"));

        assertFalse(versions.isEmpty());
        ModrinthSource.Version first = versions.getFirst();
        assertEquals("26.1.2", first.gameVersion());
        assertTrue(first.files().getFirst().fileName().endsWith(".jar"));
        assertTrue(first.files().getFirst().url().startsWith("https://cdn.modrinth.com/"));
        assertTrue(first.files().getFirst().sha512() != null);
    }

    // Sponge / maven

    @Test
    void spongeMetadataIsSortedByGameVersionThenBuild() throws IOException {
        List<String> versions = SpongeMavenSource.parseMetadata(fixture("sponge-maven-metadata.xml"), "spongevanilla");

        assertFalse(versions.isEmpty());
        assertEquals("26.4", SpongeMavenSource.minecraftPart(versions.getFirst()));
        int firstBuild = Integer.parseInt(versions.getFirst().replaceAll(".*RC(\\d+)", "$1"));
        int lastBuild = Integer.parseInt(versions.getLast().replaceAll(".*RC(\\d+)", "$1"));
        assertTrue(firstBuild >= lastBuild);
    }

    @Test
    void spongeMinecraftPartIsUsedForJava() {
        assertEquals("26.4", SpongeMavenSource.minecraftPart("26.4-22.0.0-RC2974"));
        assertEquals("1.20.1", SpongeMavenSource.minecraftPart("1.20.1-14.0.0-RC1"));
    }

    // Jenkins в режиме сборок (Canvas)

    @Test
    void jenkinsBuildsModeArtifactsAreJars() throws IOException {
        List<JenkinsSource.Build> builds =
                JenkinsSource.parseBuilds(fixture("jenkins-canvas.json"), "canvas-build.*\\.jar", "canvas");

        assertFalse(builds.isEmpty());
        JenkinsSource.Artifact artifact = builds.getFirst().artifacts().getFirst();
        assertTrue(artifact.path().contains("canvas-server/build/libs/"));
        assertTrue(artifact.fileName().endsWith(".jar"));
    }

    // Каталог: волна A должна быть доступна

    @Test
    void waveACoresAreInCatalogAndAvailable() {
        var catalog = io.serverloader.meta.CoreCatalog.loadDefault();

        for (String id : List.of("vanilla", "paper", "folia", "purpur", "leaf", "leaves", "gale",
                "canvas", "lophine", "velocity", "bungeecord", "nanolimbo", "spongevanilla", "mohist", "cardboard")) {
            CoreDefinition core = catalog.require(id);
            assertTrue(core.available(), "ядро " + id + " должно быть доступно");
            assertFalse(core.artifact().template().isBlank(), "у " + id + " нет шаблона артефакта");
        }
    }
}

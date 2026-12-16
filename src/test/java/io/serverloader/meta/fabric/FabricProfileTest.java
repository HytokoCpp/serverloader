package io.serverloader.meta.fabric;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class FabricProfileTest {

    static String fixture(String name) throws IOException {
        try (InputStream in = FabricProfileTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void legacyFabricProfileHasClientNativesThatServerDoesNotNeed() throws IOException {
        FabricProfile profile = FabricProfile.parse(fixture("legacyfabric-server-profile-1.12.2.json"));

        assertEquals("1.12.2", profile.inheritsFrom());
        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotServer", profile.mainClass());
        assertTrue(profile.libraries().stream().anyMatch(FabricProfile.Library::natives),
                "в профиле 1.12.2 есть клиентская lwjgl-platform с natives");
        assertEquals(1, profile.libraries().stream().filter(FabricProfile.Library::natives).count());
        assertFalse(profile.libraries().stream().filter(library -> !library.natives()).toList().isEmpty());
    }

    @Test
    void libraryPathIsMavenCoordinates() throws IOException {
        FabricProfile profile = FabricProfile.parse(fixture("legacyfabric-server-profile-1.12.2.json"));
        FabricProfile.Library intermediary = profile.libraries().stream()
                .filter(library -> library.name().startsWith("net.legacyfabric:intermediary"))
                .findFirst()
                .orElseThrow();

        assertEquals("net/legacyfabric/intermediary/1.12.2/intermediary-1.12.2.jar", intermediary.mavenPath());
        assertEquals("https://maven.legacyfabric.net/", intermediary.baseUrl());
        assertEquals("https://maven.legacyfabric.net/net/legacyfabric/intermediary/1.12.2/intermediary-1.12.2.jar",
                intermediary.downloadUrl());
        assertFalse(intermediary.natives());
    }

    @Test
    void defaultLauncherIsFabricServerLauncher() throws IOException {
        FabricProfile profile = FabricProfile.parse(fixture("legacyfabric-server-profile-1.12.2.json"));

        assertEquals("net.fabricmc.loader.impl.launch.server.FabricServerLauncher", profile.launchMainClass());
    }

    @Test
    void quiltProfileUsesOwnLauncherMainClass() throws IOException {
        FabricProfile profile = FabricProfile.parse(fixture("quilt-server-profile-26.3.json"));

        assertEquals("26.3", profile.inheritsFrom());
        assertEquals("org.quiltmc.loader.impl.launch.server.QuiltServerLauncher", profile.launchMainClass());
        assertTrue(profile.libraries().stream().anyMatch(library ->
                library.name().startsWith("org.quiltmc:quilt-loader")));
    }

    @Test
    void libraryUrlDefaultsToFabricMavenAndKeepsClassifier() {
        FabricProfile profile = FabricProfile.parse("""
                {"id":"x","inheritsFrom":"1.21.11","mainClass":"KnotServer",
                 "libraries":[
                   {"name":"org.ow2.asm:asm:9.10.1"},
                   {"name":"net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7:natives-osx","url":"https://maven.fabricmc.net/"}
                 ]}
                """);

        FabricProfile.Library plain = profile.libraries().getFirst();
        assertEquals("https://maven.fabricmc.net/", plain.baseUrl());
        assertEquals("org/ow2/asm/asm/9.10.1/asm-9.10.1.jar", plain.mavenPath());

        FabricProfile.Library classifier = profile.libraries().get(1);
        assertEquals("net/fabricmc/sponge-mixin/0.17.5+mixin.0.8.7/sponge-mixin-0.17.5+mixin.0.8.7-natives-osx.jar",
                classifier.mavenPath());
    }
}

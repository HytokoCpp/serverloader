package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerManifestTest {

    private ServerManifest sample() {
        Profile profile = new Profile("21", new Memory(1024, 4096),
                java.util.List.of("-XX:+UseG1GC"), java.util.List.of("-Dfoo=bar"), 25565, true, 15);
        return ServerManifest.create("survival", "paper", "1.21.11", "133",
                "server.jar", "sha256", "a".repeat(64), profile);
    }

    @Test
    void roundTripsThroughDisk(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(ServerManifest.FILE_NAME);
        sample().write(file);

        ServerManifest read = ServerManifest.read(file);

        assertEquals(ServerManifest.CURRENT_SCHEMA, read.schema());
        assertEquals(ServerManifest.MANAGED_BY, read.managedBy());
        assertEquals("survival", read.name());
        assertEquals("paper", read.core().id());
        assertEquals("1.21.11", read.core().version());
        assertEquals("133", read.core().build());
        assertEquals("server.jar", read.jar().file());
        assertEquals("sha256", read.jar().algo());
        assertEquals("a".repeat(64), read.jar().checksum());
        assertEquals(Profile.DEFAULT_NAME, read.defaultProfile());
        assertEquals("21", read.profile(null).java());
        assertEquals(4096, read.profile(null).memory().maxMb());
        assertTrue(read.profile(null).autoRestart());
        assertEquals(15, read.profile(null).restartDelaySec());
        assertEquals(java.util.List.of("-Dfoo=bar"), read.profile(null).serverArgs());
    }

    @Test
    void writesReadableJsonWithExpectedKeys() throws IOException {
        ServerManifest manifest = sample();

        var json = manifest.toJson();

        assertTrue(json.has("managedBy"));
        assertTrue(json.has("defaultProfile"));
        assertEquals("paper", Json.string(json.getAsJsonObject("core"), "id"));
        assertEquals("sha256", Json.string(json.getAsJsonObject("jar"), "algo"));
    }

    @Test
    void defaultProfileIsUsedWhenNoneRequested(@TempDir Path dir) throws IOException {
        ServerManifest manifest = sample()
                .withProfile("prod", Profile.ofMemory(new Memory(4096, 4096)))
                .withDefaultProfile("prod");
        Path file = dir.resolve(ServerManifest.FILE_NAME);
        manifest.write(file);

        ServerManifest read = ServerManifest.read(file);

        assertEquals("prod", read.defaultProfile());
        assertEquals(4096, read.profile(null).memory().maxMb());
        assertEquals(2, read.profiles().size());
    }

    @Test
    void unknownProfileIsAClearError(@TempDir Path dir) throws IOException {
        ServerManifest manifest = sample();
        Path file = dir.resolve(ServerManifest.FILE_NAME);
        manifest.write(file);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> ServerManifest.read(file).profile("nope"));
        assertTrue(error.getMessage().contains("default"));
    }

    @Test
    void removingDefaultProfileFallsBackToAnother() {
        ServerManifest manifest = sample()
                .withProfile("prod", Profile.ofMemory(new Memory(4096, 4096)))
                .withoutProfile(Profile.DEFAULT_NAME);

        assertEquals("prod", manifest.defaultProfile());
        assertFalse(manifest.profiles().containsKey(Profile.DEFAULT_NAME));
    }

    @Test
    void foreignJsonIsRejected(@TempDir Path dir) throws IOException {
        Path file = dir.resolve(ServerManifest.FILE_NAME);
        Files.writeString(file, "{\"name\": \"x\"}");

        assertThrows(ServerLoaderException.class, () -> ServerManifest.read(file));
    }

    @Test
    void profileJsonDefaultsAreSafe() {
        Profile profile = Profile.fromJson(new com.google.gson.JsonObject());

        assertEquals(Profile.AUTO_JAVA, profile.java());
        assertEquals(Memory.DEFAULT, profile.memory());
        assertNull(profile.port());
        assertFalse(profile.autoRestart());
    }
}

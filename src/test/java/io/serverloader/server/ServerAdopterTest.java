package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.meta.CoreCatalog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerAdopterTest {

    private final CoreCatalog catalog = CoreCatalog.loadDefault();

    private List<String> listing(Path dir) throws IOException {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.map(file -> file.getFileName().toString())
                    .collect(Collectors.toList());
        }
    }

    @Test
    void adoptsPaperFolderAndWritesOnlyServerJson(@TempDir Path temp) throws IOException {
        ServerLoaderHome home = ServerLoaderHome.at(temp.resolve("home"));
        Path dir = home.serversDir().resolve("paper1");
        Files.createDirectories(dir.resolve("world"));
        TestJars.paperclip(dir.resolve("server.jar"), "paper", "26.4");
        Files.writeString(dir.resolve("server.properties"), "server-port=2556\n");
        Files.writeString(dir.resolve("world/level.dat"), "world");
        List<String> before = listing(dir);

        ServerAdopter.Outcome outcome = ServerAdopter.adopt(home, catalog,
                new ServerAdopter.Request(dir, null, null, null, null));

        assertEquals(ServerManifest.STATUS_ADOPTED, outcome.manifest().status());
        assertEquals("paper", outcome.manifest().core().id());
        assertEquals("26.4", outcome.manifest().core().version());
        assertEquals("server.jar", outcome.manifest().jarFile());
        assertEquals(2556, outcome.manifest().profile(null).port());
        assertFalse(outcome.indexed());
        List<String> after = listing(dir);
        assertEquals(before.size() + 1, after.size(), "adopt создаёт только server.json: " + after);
        assertTrue(after.contains(ServerManifest.FILE_NAME));
        assertEquals("world", Files.readString(dir.resolve("world/level.dat")));
        assertEquals(ServerManifest.STATUS_ADOPTED,
                ServerManifest.read(dir.resolve(ServerManifest.FILE_NAME)).status());
    }

    @Test
    void refusesFolderThatIsAlreadyConnected(@TempDir Path temp) throws IOException {
        ServerLoaderHome home = ServerLoaderHome.at(temp.resolve("home"));
        Path dir = home.serversDir().resolve("paper1");
        Files.createDirectories(dir);
        TestJars.paperclip(dir.resolve("server.jar"), "paper", "26.4");
        ServerAdopter.adopt(home, catalog, new ServerAdopter.Request(dir, null, null, null, null));

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> ServerAdopter.adopt(home, catalog,
                        new ServerAdopter.Request(dir, null, null, null, null)));
        assertTrue(error.getMessage().contains(ServerManifest.FILE_NAME));
    }

    @Test
    void externalFolderIsRegisteredByName(@TempDir Path temp) throws IOException {
        ServerLoaderHome home = ServerLoaderHome.at(temp.resolve("home"));
        Path dir = temp.resolve("srv/paper-one");
        Files.createDirectories(dir);
        TestJars.paperclip(dir.resolve("minecraft.jar"), "paper", "26.4");
        Files.createDirectories(home.serversDir());

        ServerAdopter.Outcome outcome = ServerAdopter.adopt(home, catalog,
                new ServerAdopter.Request(dir, "paper-one", null, null, null));

        assertTrue(outcome.indexed());
        assertTrue(Files.isRegularFile(home.root().resolve(AdoptedIndex.FILE_NAME)));
        ServerRegistry registry = new ServerRegistry(home);
        assertEquals(List.of("paper-one"), registry.all().stream().map(ServerRegistry.Entry::name).toList());
        assertEquals(dir.toAbsolutePath().normalize(), registry.resolve("paper-one").dir());
        assertTrue(registry.find("paper-one").orElseThrow().managed());
    }

    @Test
    void aliasInsideServersIsResolvedByName(@TempDir Path temp) throws IOException {
        ServerLoaderHome home = ServerLoaderHome.at(temp.resolve("home"));
        Path dir = home.serversDir().resolve("folder");
        Files.createDirectories(dir);
        TestJars.paperclip(dir.resolve("server.jar"), "paper", "26.4");

        ServerAdopter.Outcome outcome = ServerAdopter.adopt(home, catalog,
                new ServerAdopter.Request(dir, "alias", null, null, null));

        assertTrue(outcome.indexed());
        ServerRegistry registry = new ServerRegistry(home);
        assertEquals("alias", registry.all().get(0).name());
        assertEquals(dir.toAbsolutePath().normalize(), registry.resolve("alias").dir());
    }

    @Test
    void nameCollisionIsRefusedBeforeAnyFileIsWritten(@TempDir Path temp) throws IOException {
        ServerLoaderHome home = ServerLoaderHome.at(temp.resolve("home"));
        Path taken = home.serversDir().resolve("survival");
        Files.createDirectories(taken);
        Path external = temp.resolve("elsewhere/mc");
        Files.createDirectories(external);
        TestJars.paperclip(external.resolve("server.jar"), "paper", "26.4");

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> ServerAdopter.adopt(home, catalog,
                        new ServerAdopter.Request(external, "survival", null, null, null)));
        assertTrue(error.getMessage().contains("занято"));
        assertFalse(Files.exists(external.resolve(ServerManifest.FILE_NAME)),
                "при конфликте имени server.json не должен появиться");
    }

    @Test
    void explicitFlagsRescueUnknownJar(@TempDir Path temp) throws IOException {
        ServerLoaderHome home = ServerLoaderHome.at(temp.resolve("home"));
        Path dir = home.serversDir().resolve("custom");
        Files.createDirectories(dir);
        TestJars.withManifest(dir.resolve("server.jar"), "com.example.Main");

        ServerAdopter.Outcome outcome = ServerAdopter.adopt(home, catalog,
                new ServerAdopter.Request(dir, null, "paper", "1.21.4", "21"));

        assertEquals("paper", outcome.manifest().core().id());
        assertEquals("1.21.4", outcome.manifest().core().version());
        assertEquals("server.jar", outcome.manifest().jarFile());
        assertEquals("21", outcome.manifest().profile(null).java());
    }

    @Test
    void undeterminedFolderShowsFindingsAndFlags(@TempDir Path temp) throws IOException {
        ServerLoaderHome home = ServerLoaderHome.at(temp.resolve("home"));
        Path dir = home.serversDir().resolve("empty");
        Files.createDirectories(dir);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> ServerAdopter.adopt(home, catalog,
                        new ServerAdopter.Request(dir, null, null, null, null)));
        assertTrue(error.getMessage().contains("--core"));
        assertTrue(error.getMessage().contains("--version"));
        assertTrue(error.getMessage().contains("Что нашлось"));
        assertFalse(Files.exists(dir.resolve(ServerManifest.FILE_NAME)));
    }
}

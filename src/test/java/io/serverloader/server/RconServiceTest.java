package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.run.ProcessControl;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RconServiceTest {

    private ServerRegistry.Entry entry(Path temp) throws IOException {
        ServerLoaderHome home = ServerLoaderHome.at(temp.resolve("home"));
        Path dir = home.serversDir().resolve("surv");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("server.jar"), "jar");
        ServerManifest manifest = ServerManifest.create("surv", "paper", "1.21.11", "133",
                "server.jar", "sha256", "a".repeat(64), Profile.ofMemory(Memory.DEFAULT));
        manifest.write(dir.resolve(ServerManifest.FILE_NAME));
        return new ServerRegistry.Entry("surv", ServerLayout.of(dir), manifest);
    }

    private int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    @Test
    void enableWritesRconAndKeepsCommentsAndOtherKeys(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp);
        Files.writeString(entry.layout().propertiesFile(), """
                # мой комментарий
                server-port=25565
                motd=важно не потерять
                enable-rcon=false
                """);

        RconService.Settings settings = RconService.enable(entry, freePort(), false);

        assertTrue(settings.enabled());
        assertEquals(16, settings.password().length());
        assertTrue(settings.password().chars().allMatch(Character::isLetterOrDigit));

        String properties = Files.readString(entry.layout().propertiesFile());
        assertTrue(properties.contains("# мой комментарий"));
        assertTrue(properties.contains("server-port=25565"));
        assertTrue(properties.contains("motd=важно не потерять"));
        assertTrue(properties.contains("enable-rcon=true"));
        assertTrue(properties.contains("rcon.port=" + settings.port()));
        assertTrue(properties.contains("rcon.password=" + settings.password()));

        ServerManifest.Rcon stored = ServerManifest.read(entry.layout().manifestFile()).rcon();
        assertNotNull(stored);
        assertEquals(settings.password(), stored.password());
        assertEquals(settings.port(), stored.port());
        assertEquals(Boolean.TRUE, stored.enabled());

        RconService.Settings read = RconService.read(entry.layout(),
                ServerManifest.read(entry.layout().manifestFile()));
        assertEquals(settings, read);
    }

    @Test
    void enableCreatesPropertiesWhenMissing(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp);
        assertFalse(Files.exists(entry.layout().propertiesFile()));

        RconService.Settings settings = RconService.enable(entry, freePort(), false);

        String properties = Files.readString(entry.layout().propertiesFile());
        assertTrue(properties.contains("server-port=25565"));
        assertTrue(properties.contains("rcon.password=" + settings.password()));
        assertTrue(properties.contains("enable-rcon=true"));
    }

    @Test
    void disableKeepsPasswordAndPort(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp);
        RconService.Settings enabled = RconService.enable(entry, freePort(), false);

        RconService.Settings disabled = RconService.disable(entry, false);

        assertFalse(disabled.enabled());
        assertEquals(enabled.port(), disabled.port());
        assertEquals(enabled.password(), disabled.password());

        String properties = Files.readString(entry.layout().propertiesFile());
        assertTrue(properties.contains("enable-rcon=false"));
        assertTrue(properties.contains("rcon.password=" + enabled.password()));
        assertTrue(properties.contains("rcon.port=" + enabled.port()));

        ServerManifest.Rcon stored = ServerManifest.read(entry.layout().manifestFile()).rcon();
        assertEquals(Boolean.FALSE, stored.enabled());
        assertEquals(enabled.password(), stored.password());

        RconService.Settings read = RconService.read(entry.layout(),
                ServerManifest.read(entry.layout().manifestFile()));
        assertFalse(read.enabled());
        assertEquals(enabled.password(), read.password());
    }

    @Test
    void readFallsBackToManifestWhenPropertiesHaveNoRcon(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp);
        Files.writeString(entry.layout().propertiesFile(), "server-port=25565\n");
        ServerManifest.read(entry.layout().manifestFile())
                .withRcon(new ServerManifest.Rcon("saved-password", 25580, true))
                .write(entry.layout().manifestFile());

        RconService.Settings settings = RconService.read(entry.layout(),
                ServerManifest.read(entry.layout().manifestFile()));

        assertTrue(settings.enabled());
        assertEquals(25580, settings.port());
        assertEquals("saved-password", settings.password());
    }

    @Test
    void enableRejectsBusyPort(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp);
        try (ServerSocket busy = new ServerSocket(0)) {
            ServerLoaderException error = assertThrows(ServerLoaderException.class,
                    () -> RconService.enable(entry, busy.getLocalPort(), false));
            assertTrue(error.getMessage().contains("занят"));
        }
    }

    @Test
    void enableRefusesRunningServerWithoutStop(@TempDir Path temp) throws Exception {
        ServerRegistry.Entry entry = entry(temp);
        boolean windows = System.getProperty("os.name", "")
                .toLowerCase(java.util.Locale.ROOT).contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        Path classes = Path.of(SleepMain.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI());
        Process process = new ProcessBuilder(java.toString(),
                "-Dserverloader.test.dir=" + entry.layout().dir(),
                "-cp", classes.toString(), SleepMain.class.getName(), "20000").start();
        try {
            new RunningInfo(process.pid(), "default", "server.jar", Instant.now(),
                    process.info().commandLine().orElse("")).write(entry.layout());

            ServerLoaderException error = assertThrows(ServerLoaderException.class,
                    () -> RconService.enable(entry, freePort(), false));
            assertTrue(error.getMessage().contains("--stop"));
            assertFalse(Files.exists(entry.layout().propertiesFile()));
        } finally {
            process.destroyForcibly();
            process.waitFor();
            RunningInfo.clear(entry.layout());
        }
        assertFalse(ProcessControl.isRunning(entry.layout()));
    }

    @Test
    void commandExplainsDisabledRcon(@TempDir Path temp) throws Exception {
        ServerRegistry.Entry entry = entry(temp);
        Files.writeString(entry.layout().propertiesFile(), "enable-rcon=false\n");
        boolean windows = System.getProperty("os.name", "")
                .toLowerCase(java.util.Locale.ROOT).contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        Path classes = Path.of(SleepMain.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI());
        Process process = new ProcessBuilder(java.toString(),
                "-Dserverloader.test.dir=" + entry.layout().dir(),
                "-cp", classes.toString(), SleepMain.class.getName(), "20000").start();
        try {
            new RunningInfo(process.pid(), "default", "server.jar", Instant.now(),
                    process.info().commandLine().orElse("")).write(entry.layout());

            ServerLoaderException error = assertThrows(ServerLoaderException.class,
                    () -> RconService.command(entry, "list"));
            assertTrue(error.getMessage().contains("RCON у сервера surv выключен"));
        } finally {
            process.destroyForcibly();
            process.waitFor();
            RunningInfo.clear(entry.layout());
        }
    }

    @Test
    void commandExplainsStoppedServer(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp);
        RconService.enable(entry, freePort(), false);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> RconService.command(entry, "list"));
        assertTrue(error.getMessage().contains("не запущен"));
    }

    @Test
    void randomPasswordIsUniqueEnough() {
        String first = RconService.randomPassword();
        String second = RconService.randomPassword();
        assertEquals(16, first.length());
        assertFalse(first.equals(second));
    }
}

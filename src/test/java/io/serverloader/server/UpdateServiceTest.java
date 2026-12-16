package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.run.ProcessControl;
import io.serverloader.util.Checksum;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UpdateServiceTest {

    private static final class StubProvider implements CoreProvider {

        private final CoreDefinition definition;

        private StubProvider(String install) {
            this.definition = CoreDefinition.parse(JsonParser.parseString("""
                    {"id":"paper","name":"Paper","family":"paper","sourceType":"papermc-v3",
                     "source":{"project":"paper"},
                     "versions":{"url":"https://fill.papermc.io/v3/projects/paper"},
                     "artifact":{"template":"{url}"},
                     "checksum":{"algo":"sha256","where":"response"},
                     "install":"%s","java":"minecraft"}
                    """.formatted(install)).getAsJsonObject());
        }

        @Override
        public CoreDefinition definition() {
            return definition;
        }

        @Override
        public List<String> listVersions() {
            return List.of("1.21.11", "1.20.4");
        }

        @Override
        public List<String> listBuilds(String version) {
            return List.of(version.equals("1.21.11") ? "133" : "435");
        }

        @Override
        public CoreArtifact resolve(String version, String build) {
            boolean next = version.equals("1.21.11");
            return new CoreArtifact(version, next ? "133" : "435",
                    "https://example/" + version + ".jar",
                    Checksum.sha256((next ? "a" : "b").repeat(64)),
                    "paper-" + version + ".jar", next ? 21 : 17, definition.install());
        }
    }

    private ServerRegistry.Entry entry(Path temp, String version, String build, String checksum)
            throws IOException {
        ServerLoaderHome home = ServerLoaderHome.at(temp.resolve("home"));
        Path dir = home.serversDir().resolve("surv");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("server.jar"), "jar-" + version);
        ServerManifest manifest = ServerManifest.create("surv", "paper", version, build,
                "server.jar", "sha256", checksum, Profile.ofMemory(Memory.DEFAULT));
        manifest.write(dir.resolve(ServerManifest.FILE_NAME));
        return new ServerRegistry.Entry("surv", ServerLayout.of(dir), manifest);
    }

    @Test
    void planShowsVersionJavaAndBuildChange(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp, "1.20.4", "435", "b".repeat(64));
        UpdateService service = new UpdateService(ServerLoaderHome.at(temp.resolve("home")), null, null);

        UpdateService.Plan plan = service.plan(entry, new StubProvider("jar"), "1.21.11", null);

        assertEquals("1.21.11", plan.artifact().version());
        assertEquals("133", plan.artifact().build());
        assertEquals(17, plan.currentJava());
        assertEquals(21, plan.artifact().javaMajor());
        assertFalse(plan.sameBuild());
        assertFalse(plan.sameChecksum());
        assertFalse(plan.noChange());
    }

    @Test
    void planWithoutTargetKeepsCurrentVersionAndSeesNoChange(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp, "1.20.4", "435", "b".repeat(64));
        UpdateService service = new UpdateService(ServerLoaderHome.at(temp.resolve("home")), null, null);

        UpdateService.Plan plan = service.plan(entry, new StubProvider("jar"), null, null);

        assertEquals("1.20.4", plan.artifact().version());
        assertTrue(plan.sameBuild());
        assertTrue(plan.sameChecksum());
        assertTrue(plan.noChange());
    }

    @Test
    void unknownTargetVersionPointsToCoresVersions(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp, "1.20.4", "435", "b".repeat(64));
        UpdateService service = new UpdateService(ServerLoaderHome.at(temp.resolve("home")), null, null);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.plan(entry, new StubProvider("jar"), "1.99", null));
        assertTrue(error.getMessage().contains("cores versions"));
    }

    @Test
    void forgeTargetUpdateIsRefusedBecauseRollbackCannotRestoreLibraries(@TempDir Path temp)
            throws IOException {
        ServerRegistry.Entry entry = entry(temp, "1.20.1", "47.2.0", "b".repeat(64));
        UpdateService service = new UpdateService(ServerLoaderHome.at(temp.resolve("home")), null, null);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.plan(entry, new StubProvider("forge_installer"), "1.20.2", null));
        assertTrue(error.getMessage().contains("--to"));
        assertTrue(error.getMessage().contains("libraries"));
    }

    @Test
    void backupIsCreatedUnlessExplicitlySkipped(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp, "1.20.4", "435", "b".repeat(64));
        UpdateService service = new UpdateService(ServerLoaderHome.at(temp.resolve("home")), null, null);

        assertFalse(service.backup(entry, true, null).isPresent());
        var backup = service.backup(entry, false, null);
        assertTrue(backup.isPresent());
        assertTrue(Files.isRegularFile(backup.get().summary().archive()));
    }

    @Test
    void rollbackReturnsPreviousJarAndManifestFields(@TempDir Path temp) throws IOException {
        ServerRegistry.Entry entry = entry(temp, "1.20.4", "435", "b".repeat(64));
        ServerLoaderHome home = ServerLoaderHome.at(temp.resolve("home"));
        UpdateService service = new UpdateService(home, null, null);
        UpdateRollback.save(entry.layout(), entry.manifest());

        Files.writeString(entry.layout().jarFile("server.jar"), "jar-after");
        entry.manifest()
                .withCore(new ServerManifest.Core("paper", "1.21.11", "133"))
                .withJar(new ServerManifest.Jar("server.jar", "sha256", "a".repeat(64)))
                .write(entry.layout().manifestFile());

        UpdateService.RollbackResult result = service.rollback(entry, true, false, null);

        assertEquals("jar-1.20.4", Files.readString(entry.layout().jarFile("server.jar")));
        ServerManifest rolledBack = ServerManifest.read(entry.layout().manifestFile());
        assertEquals("1.20.4", rolledBack.core().version());
        assertEquals("435", rolledBack.core().build());
        assertEquals("b".repeat(64), rolledBack.jar().checksum());
        assertEquals("1.20.4", result.point().core().version());
        assertFalse(Files.exists(entry.layout().dir().resolve(UpdateRollback.DIR)));

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.rollback(entry, true, false, null));
        assertTrue(error.getMessage().contains("Точки отката нет"));
    }

    @Test
    void runningServerIsRefusedWithoutStop(@TempDir Path temp) throws Exception {
        ServerRegistry.Entry entry = entry(temp, "1.20.4", "435", "b".repeat(64));
        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        Path classes = Path.of(SleepMain.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI());
        Process process = new ProcessBuilder(java.toString(),
                "-Dserverloader.test.dir=" + entry.layout().dir(),
                "-cp", classes.toString(),
                SleepMain.class.getName(), "20000").start();
        try {
            new RunningInfo(process.pid(), "default", "server.jar", Instant.now(),
                    process.info().commandLine().orElse("")).write(entry.layout());
            ServerLoaderException error = assertThrows(ServerLoaderException.class,
                    () -> UpdateService.requireStopped(entry, false));
            assertTrue(error.getMessage().contains("--stop"));
        } finally {
            process.destroyForcibly();
            process.waitFor();
            RunningInfo.clear(entry.layout());
        }
        assertFalse(ProcessControl.isRunning(entry.layout()));
    }
}

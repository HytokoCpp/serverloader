package io.serverloader.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.server.Memory;
import io.serverloader.server.Profile;
import io.serverloader.server.RunningInfo;
import io.serverloader.server.ServerLayout;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import io.serverloader.server.SleepMain;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContentServiceTest {

    private static final String SHA = "a".repeat(128);

    private static final class Stub implements Modrinth {

        private Modrinth.Project project;
        private List<Modrinth.Version> versions;

        private Stub(Modrinth.Project project, List<Modrinth.Version> versions) {
            this.project = project;
            this.versions = versions;
        }

        @Override
        public List<SearchHit> search(String query, String projectType, int limit) {
            return List.of();
        }

        @Override
        public Project project(String idOrSlug) {
            return project;
        }

        @Override
        public List<Version> versions(String idOrSlug) {
            return versions;
        }
    }

    private ServerLoaderHome home;
    private Path dir;
    private ServerRegistry.Entry entry;

    private void server(Path temp, String coreId, String version) throws IOException {
        home = ServerLoaderHome.at(temp.resolve("home"));
        dir = home.serversDir().resolve("surv");
        Files.createDirectories(dir);
        ServerManifest manifest = ServerManifest.create("surv", coreId, version, null,
                "server.jar", "none", "", Profile.ofMemory(Memory.DEFAULT));
        manifest.write(dir.resolve(ServerManifest.FILE_NAME));
        Files.writeString(dir.resolve("server.jar"), "jar");
        entry = new ServerRegistry.Entry("surv", ServerLayout.of(dir), manifest);
    }

    private static Modrinth.Project project(String clientSide, String serverSide) {
        return new Modrinth.Project("Vebnzrzj", "luckperms", "LuckPerms", "mod",
                List.of("mod", "plugin"), clientSide, serverSide,
                List.of("bukkit", "paper", "fabric"), List.of("26.2", "26.4"), 10);
    }

    private static Modrinth.Version version(String number, String file, List<String> loaders,
                                           List<String> games) {
        return new Modrinth.Version(number, "Vebnzrzj", number, number, "release",
                games, loaders, Instant.parse("2026-12-10T20:31:06Z"),
                List.of(new Modrinth.File("https://cdn.modrinth.com/" + file, file, true,
                        1024, SHA)), List.of());
    }

    private ContentService.Fetcher fetcher(Path temp) {
        return file -> {
            Path cached = temp.resolve("fetched").resolve(file.filename());
            try {
                Files.createDirectories(cached.getParent());
                Files.writeString(cached, "content-" + file.filename());
            } catch (IOException e) {
                throw new ServerLoaderException("тест не смог подготовить файл", e);
            }
            return cached;
        };
    }

    @Test
    void addChoosesVersionForServerGameVersionAndWritesManifest(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("unsupported", "required"), List.of(
                version("v2", "LuckPerms-2.jar", List.of("paper"), List.of("26.4")),
                version("v1", "LuckPerms-1.jar", List.of("paper"), List.of("26.2"))));
        ContentService service = new ContentService(home, stub);

        ContentService.AddPlan plan = service.planAdd(entry, "luckperms", null, null);

        assertEquals("v1", plan.version().versionNumber());
        assertEquals("plugins/LuckPerms-1.jar", plan.filePath());
        ContentService.AddResult result = service.add(entry, plan, fetcher(temp), false);

        assertTrue(Files.isRegularFile(result.file()));
        ServerManifest manifest = ServerManifest.read(dir.resolve(ServerManifest.FILE_NAME));
        assertEquals(1, manifest.content().size());
        ServerManifest.Content content = manifest.content().get(0);
        assertEquals("luckperms", content.slug());
        assertEquals("v1", content.version());
        assertEquals("plugins/LuckPerms-1.jar", content.file());
        assertEquals(SHA, content.sha512());
        assertEquals(List.of("26.2"), content.gameVersions());
    }

    @Test
    void listShowsManagedAndManualFiles(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("unsupported", "required"), List.of(
                version("v1", "LuckPerms-1.jar", List.of("paper"), List.of("26.2"))));
        ContentService service = new ContentService(home, stub);
        ContentService.AddPlan plan = service.planAdd(entry, "luckperms", null, null);
        service.add(entry, plan, fetcher(temp), false);
        Files.writeString(dir.resolve("plugins/Manual.jar"), "manual");

        List<ContentService.Item> items = service.list(entry);

        assertEquals(2, items.size());
        assertEquals("LuckPerms", items.get(0).name());
        assertTrue(items.get(0).managed());
        assertEquals("да", items.get(0).supported());
        assertEquals("Manual.jar", items.get(1).name());
        assertFalse(items.get(1).managed());
        assertEquals("вручную", items.get(1).source());
    }

    @Test
    void updateKeepsOldFileInPluginBackup(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("unsupported", "required"), List.of(
                version("v1", "LuckPerms-1.jar", List.of("paper"), List.of("26.2"))));
        ContentService service = new ContentService(home, stub);
        ContentService.AddPlan plan = service.planAdd(entry, "luckperms", null, null);
        service.add(entry, plan, fetcher(temp), false);

        stub.versions = List.of(version("v2", "LuckPerms-2.jar", List.of("paper"), List.of("26.2")));
        List<ContentService.UpdatePlan> plans = service.planUpdates(entry, null);
        assertTrue(plans.get(0).changed());
        List<ContentService.UpdateResult> results = service.update(entry, plans, fetcher(temp), false);

        assertEquals(1, results.size());
        assertTrue(results.get(0).backup().startsWith(dir.resolve(ContentService.BACKUP_DIR)));
        assertTrue(Files.isRegularFile(results.get(0).backup()));
        assertEquals("content-LuckPerms-1.jar", Files.readString(results.get(0).backup()));
        assertTrue(Files.isRegularFile(dir.resolve("plugins/LuckPerms-2.jar")));
        assertFalse(Files.exists(dir.resolve("plugins/LuckPerms-1.jar")));
        ServerManifest manifest = ServerManifest.read(dir.resolve(ServerManifest.FILE_NAME));
        assertEquals("v2", manifest.content().get(0).version());
        assertEquals("plugins/LuckPerms-2.jar", manifest.content().get(0).file());
    }

    @Test
    void removeDeletesManagedAndManualFiles(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("unsupported", "required"), List.of(
                version("v1", "LuckPerms-1.jar", List.of("paper"), List.of("26.2"))));
        ContentService service = new ContentService(home, stub);
        ContentService.AddPlan plan = service.planAdd(entry, "luckperms", null, null);
        service.add(entry, plan, fetcher(temp), false);

        ContentService.RemoveResult managed = service.remove(entry, "luckperms", false);
        assertFalse(managed.manual());
        assertFalse(Files.exists(dir.resolve("plugins/LuckPerms-1.jar")));
        assertEquals(0, ServerManifest.read(dir.resolve(ServerManifest.FILE_NAME)).content().size());

        Files.writeString(dir.resolve("plugins/Manual.jar"), "manual");
        ContentService.RemoveResult manual = service.remove(entry, "Manual.jar", false);
        assertTrue(manual.manual());
        assertFalse(Files.exists(dir.resolve("plugins/Manual.jar")));
    }

    @Test
    void clientOnlyProjectIsRefused(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("required", "unsupported"), List.of(
                version("v1", "Client.jar", List.of("fabric"), List.of("26.2"))));
        ContentService service = new ContentService(home, stub);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.planAdd(entry, "luckperms", null, null));
        assertTrue(error.getMessage().contains("клиентский"));
    }

    @Test
    void versionWithoutServerLoaderIsRefused(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("optional", "optional"), List.of(
                version("v1", "Fabric.jar", List.of("fabric"), List.of("26.2"))));
        ContentService service = new ContentService(home, stub);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.planAdd(entry, "luckperms", null, null));
        assertTrue(error.getMessage().contains("нет версий для"));
    }

    @Test
    void missingGameVersionSuggestsFlag(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("unsupported", "required"), List.of(
                version("v1", "New.jar", List.of("paper"), List.of("26.4"))));
        ContentService service = new ContentService(home, stub);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.planAdd(entry, "luckperms", null, null));
        assertTrue(error.getMessage().contains("--game-version"));
    }

    @Test
    void writeOperationsRefuseRunningServerWithoutStop(@TempDir Path temp) throws Exception {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("unsupported", "required"), List.of(
                version("v1", "LuckPerms-1.jar", List.of("paper"), List.of("26.2"))));
        ContentService service = new ContentService(home, stub);
        ContentService.AddPlan plan = service.planAdd(entry, "luckperms", null, null);

        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        Path classes = Path.of(SleepMain.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI());
        Process process = new ProcessBuilder(java.toString(),
                "-Dserverloader.test.dir=" + dir.toAbsolutePath(),
                "-cp", classes.toString(),
                SleepMain.class.getName(), "20000").start();
        try {
            new RunningInfo(process.pid(), "default", "server.jar", Instant.now(),
                    process.info().commandLine().orElse("")).write(ServerLayout.of(dir));
            ServerLoaderException error = assertThrows(ServerLoaderException.class,
                    () -> service.add(entry, plan, fetcher(temp), false));
            assertTrue(error.getMessage().contains("запущен"));
            assertTrue(error.getMessage().contains("--stop"));
        } finally {
            process.destroyForcibly();
            process.waitFor();
            RunningInfo.clear(ServerLayout.of(dir));
        }
    }
}

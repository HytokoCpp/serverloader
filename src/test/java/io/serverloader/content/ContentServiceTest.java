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
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContentServiceTest {

    private static final String SHA = "a".repeat(128);

    private static final Hangar NO_HANGAR = new Hangar() {
        @Override
        public List<Project> search(String query, int limit) {
            return List.of();
        }

        @Override
        public Project project(String slug) {
            throw new ServerLoaderException("нет Hangar в тесте");
        }

        @Override
        public List<Version> versions(String slug, String platform, String gameVersion,
                                      boolean releaseOnly) {
            return List.of();
        }

        @Override
        public Version version(String slug, String version) {
            throw new ServerLoaderException("нет Hangar в тесте");
        }
    };

    private static final class Stub implements Modrinth {

        private Modrinth.Project project;
        private List<Modrinth.Version> versions;
        private final List<Modrinth.Project> extra = new ArrayList<>();

        private Stub(Modrinth.Project project, List<Modrinth.Version> versions) {
            this.project = project;
            this.versions = versions;
        }

        private void add(Modrinth.Project project, List<Modrinth.Version> versions) {
            extra.add(project);
            this.extraVersions.add(versions);
        }

        private final List<List<Modrinth.Version>> extraVersions = new ArrayList<>();

        @Override
        public List<SearchHit> search(String query, String projectType, int limit) {
            return List.of();
        }

        @Override
        public Project project(String idOrSlug) {
            if (project != null && (project.id().equals(idOrSlug) || project.slug().equals(idOrSlug))) {
                return project;
            }
            for (Project candidate : extra) {
                if (candidate.id().equals(idOrSlug) || candidate.slug().equals(idOrSlug)) {
                    return candidate;
                }
            }
            throw new ServerLoaderException("неизвестный проект " + idOrSlug);
        }

        @Override
        public List<Version> versions(String idOrSlug) {
            if (project != null && (project.id().equals(idOrSlug) || project.slug().equals(idOrSlug))) {
                return versions;
            }
            for (int i = 0; i < extra.size(); i++) {
                Project candidate = extra.get(i);
                if (candidate.id().equals(idOrSlug) || candidate.slug().equals(idOrSlug)) {
                    return extraVersions.get(i);
                }
            }
            return List.of();
        }

        @Override
        public Version version(String id) {
            List<Version> all = new ArrayList<>(versions);
            extraVersions.forEach(all::addAll);
            return all.stream().filter(version -> version.id().equals(id)).findFirst()
                    .orElseThrow(() -> new ServerLoaderException("нет версии " + id));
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
        return version(number, "Vebnzrzj", number, file, loaders, games, List.of());
    }

    private static Modrinth.Version version(String id, String projectId, String number,
                                           String file, List<String> loaders, List<String> games,
                                           List<Modrinth.Dependency> dependencies) {
        return new Modrinth.Version(id, projectId, number, number, "release",
                games, loaders, Instant.parse("2026-12-10T20:31:06Z"),
                List.of(new Modrinth.File("https://cdn.modrinth.com/" + file, file, true,
                        1024, SHA)), dependencies);
    }

    private static Modrinth.Project project(String id, String slug, String title) {
        return new Modrinth.Project(id, slug, title, "plugin", List.of("plugin"),
                "unsupported", "required", List.of("paper", "spigot"), List.of("26.2"), 10);
    }

    private static Modrinth.Dependency dependency(String projectId, String type) {
        return new Modrinth.Dependency(null, projectId, type);
    }

    private static final class HangarStub implements Hangar {

        private final Map<String, Project> projects = new java.util.LinkedHashMap<>();
        private final Map<String, List<Version>> versions = new java.util.LinkedHashMap<>();

        private HangarStub(Project project, List<Version> versions) {
            add(project, versions);
        }

        private void add(Project project, List<Version> versions) {
            projects.put(project.slug(), project);
            projects.put(project.id(), project);
            this.versions.put(project.slug(), versions);
            this.versions.put(project.id(), versions);
        }

        @Override
        public List<Project> search(String query, int limit) {
            return projects.values().stream().distinct()
                    .filter(project -> project.title().equalsIgnoreCase(query)
                            || project.slug().equalsIgnoreCase(query))
                    .toList();
        }

        @Override
        public Project project(String slug) {
            Project project = projects.get(slug);
            if (project == null) {
                throw new ServerLoaderException("нет проекта " + slug);
            }
            return project;
        }

        @Override
        public List<Version> versions(String slug, String platform, String gameVersion,
                                      boolean releaseOnly) {
            List<Version> candidates = versions.getOrDefault(slug, List.of());
            if (!releaseOnly) {
                return candidates;
            }
            return candidates.stream().filter(candidate -> "Release".equals(candidate.channel()))
                    .toList();
        }

        @Override
        public Version version(String slug, String version) {
            return versions.getOrDefault(slug, List.of()).stream()
                    .filter(candidate -> candidate.name().equals(version))
                    .findFirst().orElseThrow(() -> new ServerLoaderException("нет версии"));
        }
    }

    private static Hangar.Project hangarProject() {
        return new Hangar.Project("31", "ViaVersion", "ViaVersion", "desc", "misc", 100,
                java.util.Map.of("PAPER", List.of("26.2", "26.4"),
                        "VELOCITY", List.of("4.2.1")));
    }

    private static Hangar.Version hangarVersion(String name, String channel, String file,
                                                String sha256, List<String> games) {
        return hangarVersion(name, channel, file, sha256, games, List.of());
    }

    private static Hangar.Version hangarVersion(String name, String channel, String file,
                                                String sha256, List<String> games,
                                                List<Hangar.Dependency> dependencies) {
        return new Hangar.Version(name, name, channel,
                java.util.Map.of("PAPER", games),
                java.util.Map.of("PAPER", new Hangar.Download(
                        "https://hangarcdn.papermc.io/" + file, file, 1024, sha256)),
                dependencies);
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
        ContentService service = new ContentService(home, stub, NO_HANGAR);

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
        ContentService service = new ContentService(home, stub, NO_HANGAR);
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
        ContentService service = new ContentService(home, stub, NO_HANGAR);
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
        ContentService service = new ContentService(home, stub, NO_HANGAR);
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
        ContentService service = new ContentService(home, stub, NO_HANGAR);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.planAdd(entry, "luckperms", null, null));
        assertTrue(error.getMessage().contains("клиентский"));
    }

    @Test
    void versionWithoutServerLoaderIsRefused(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("optional", "optional"), List.of(
                version("v1", "Fabric.jar", List.of("fabric"), List.of("26.2"))));
        ContentService service = new ContentService(home, stub, NO_HANGAR);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.planAdd(entry, "luckperms", null, null));
        assertTrue(error.getMessage().contains("нет версий для"));
    }

    @Test
    void missingGameVersionSuggestsFlag(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("unsupported", "required"), List.of(
                version("v1", "New.jar", List.of("paper"), List.of("26.4"))));
        ContentService service = new ContentService(home, stub, NO_HANGAR);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.planAdd(entry, "luckperms", null, null));
        assertTrue(error.getMessage().contains("--game-version"));
    }

    @Test
    void writeOperationsRefuseRunningServerWithoutStop(@TempDir Path temp) throws Exception {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("unsupported", "required"), List.of(
                version("v1", "LuckPerms-1.jar", List.of("paper"), List.of("26.2"))));
        ContentService service = new ContentService(home, stub, NO_HANGAR);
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
    @Test
    void requiredDependenciesAreResolvedRecursivelyAndCyclesStop(@TempDir Path temp)
            throws IOException {
        server(temp, "paper", "26.2");
        Modrinth.Project a = project("AAAA", "alpha", "Alpha");
        Modrinth.Project b = project("BBBB", "beta", "Beta");
        Modrinth.Project c = project("CCCC", "gamma", "Gamma");
        Stub stub = new Stub(a, List.of(version("a1", "AAAA", "1.0", "Alpha.jar",
                List.of("paper"), List.of("26.2"), List.of(dependency("BBBB", "required")))));
        stub.add(b, List.of(version("b1", "BBBB", "1.0", "Beta.jar",
                List.of("paper"), List.of("26.2"), List.of(dependency("CCCC", "required")))));
        stub.add(c, List.of(version("c1", "CCCC", "1.0", "Gamma.jar",
                List.of("paper"), List.of("26.2"), List.of(dependency("AAAA", "required")))));
        ContentService service = new ContentService(home, stub, NO_HANGAR);

        ContentService.AddPlan plan = service.planAdd(entry, "alpha", null, null);

        assertEquals(List.of("beta", "gamma"), plan.dependencies().stream()
                .map(dependency -> dependency.project().slug()).toList());
        ContentService.AddResult result = service.add(entry, plan, fetcher(temp), false);

        assertEquals(3, result.installed().size());
        assertTrue(Files.isRegularFile(dir.resolve("plugins/Alpha.jar")));
        assertTrue(Files.isRegularFile(dir.resolve("plugins/Beta.jar")));
        assertTrue(Files.isRegularFile(dir.resolve("plugins/Gamma.jar")));
        assertEquals(3, ServerManifest.read(dir.resolve(ServerManifest.FILE_NAME))
                .content().size());
    }

    @Test
    void alreadyInstalledDependencyIsNotReplaced(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Modrinth.Project a = project("AAAA", "alpha", "Alpha");
        Modrinth.Project b = project("BBBB", "beta", "Beta");
        Stub stub = new Stub(a, List.of(version("a1", "AAAA", "1.0", "Alpha.jar",
                List.of("paper"), List.of("26.2"), List.of(dependency("BBBB", "required")))));
        stub.add(b, List.of(version("b1", "BBBB", "1.0", "Beta.jar",
                List.of("paper"), List.of("26.2"), List.of())));
        ContentService service = new ContentService(home, stub, NO_HANGAR);
        ServerManifest manifest = ServerManifest.read(dir.resolve(ServerManifest.FILE_NAME));
        manifest.withContent(List.of(new ServerManifest.Content("beta", "BBBB", "Beta", "0.9",
                List.of("26.2"), List.of("paper"), "plugins/Beta.jar", SHA, Instant.now(),
                "modrinth", null, "sha512"))).write(dir.resolve(ServerManifest.FILE_NAME));
        Files.createDirectories(dir.resolve("plugins"));
        Files.writeString(dir.resolve("plugins/Beta.jar"), "old-beta");

        ContentService.AddPlan plan = service.planAdd(entry, "alpha", null, null);

        assertTrue(plan.dependencies().isEmpty());
        service.add(entry, plan, fetcher(temp), false);
        assertEquals("old-beta", Files.readString(dir.resolve("plugins/Beta.jar")));
    }

    @Test
    void incompatibleDependencyRefusesEverything(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("AAAA", "alpha", "Alpha"), List.of(
                version("a1", "AAAA", "1.0", "Alpha.jar", List.of("paper"), List.of("26.2"),
                        List.of(dependency("BBBB", "incompatible")))));
        ContentService service = new ContentService(home, stub, NO_HANGAR);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.planAdd(entry, "alpha", null, null));
        assertTrue(error.getMessage().contains("несовместима"));
        assertFalse(Files.exists(dir.resolve("plugins")));
    }

    @Test
    void optionalDependencyIsOnlyReported(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("AAAA", "alpha", "Alpha"), List.of(
                version("a1", "AAAA", "1.0", "Alpha.jar", List.of("paper"), List.of("26.2"),
                        List.of(dependency("BBBB", "optional")))));
        ContentService service = new ContentService(home, stub, NO_HANGAR);

        ContentService.AddPlan plan = service.planAdd(entry, "alpha", null, null);

        assertTrue(plan.dependencies().isEmpty());
        assertTrue(plan.optional().stream().anyMatch(note -> note.contains("BBBB")));
        service.add(entry, plan, fetcher(temp), false);
        assertFalse(Files.exists(dir.resolve("plugins/Beta.jar")));
    }

    @Test
    void noDepsSkipsRequiredDependencies(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Modrinth.Project b = project("BBBB", "beta", "Beta");
        Stub stub = new Stub(project("AAAA", "alpha", "Alpha"), List.of(
                version("a1", "AAAA", "1.0", "Alpha.jar", List.of("paper"), List.of("26.2"),
                        List.of(dependency("BBBB", "required")))));
        stub.add(b, List.of(version("b1", "BBBB", "1.0", "Beta.jar",
                List.of("paper"), List.of("26.2"), List.of())));
        ContentService service = new ContentService(home, stub, NO_HANGAR);

        ContentService.AddPlan plan = service.planAdd(entry, "alpha", null, null, null, true);
        service.add(entry, plan, fetcher(temp), false);

        assertTrue(plan.dependencies().isEmpty());
        assertTrue(Files.isRegularFile(dir.resolve("plugins/Alpha.jar")));
        assertFalse(Files.exists(dir.resolve("plugins/Beta.jar")));
    }

    @Test
    void missingCompatibleDependencyFailsBeforeWriting(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Modrinth.Project b = project("BBBB", "beta", "Beta");
        Stub stub = new Stub(project("AAAA", "alpha", "Alpha"), List.of(
                version("a1", "AAAA", "1.0", "Alpha.jar", List.of("paper"), List.of("26.2"),
                        List.of(dependency("BBBB", "required")))));
        stub.add(b, List.of(version("b1", "BBBB", "1.0", "Beta.jar",
                List.of("paper"), List.of("26.4"), List.of())));
        ContentService service = new ContentService(home, stub, NO_HANGAR);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.planAdd(entry, "alpha", null, null));
        assertTrue(error.getMessage().contains("нет версии"));
        assertFalse(Files.exists(dir.resolve("plugins")));
        assertTrue(ServerManifest.read(dir.resolve(ServerManifest.FILE_NAME)).content().isEmpty());
    }

    @Test
    void dependencyChainDeeperThanFiveIsRefused(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Stub stub = new Stub(project("P0", "p0", "P0"), List.of(
                version("v0", "P0", "1.0", "P0.jar", List.of("paper"), List.of("26.2"),
                        List.of(dependency("P1", "required")))));
        for (int i = 1; i <= 6; i++) {
            String id = "P" + i;
            List<Modrinth.Dependency> deps = i == 6 ? List.of()
                    : List.of(dependency("P" + (i + 1), "required"));
            stub.add(project(id, "p" + i, "P" + i),
                    List.of(version("v" + i, id, "1.0", id + ".jar", List.of("paper"),
                            List.of("26.2"), deps)));
        }
        ContentService service = new ContentService(home, stub, NO_HANGAR);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.planAdd(entry, "p0", null, null));
        assertTrue(error.getMessage().contains("глубже 5"));
        assertFalse(Files.exists(dir.resolve("plugins")));
    }

    @Test
    void fetchFailureOfDependencyLeavesNoFiles(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Modrinth.Project b = project("BBBB", "beta", "Beta");
        Stub stub = new Stub(project("AAAA", "alpha", "Alpha"), List.of(
                version("a1", "AAAA", "1.0", "Alpha.jar", List.of("paper"), List.of("26.2"),
                        List.of(dependency("BBBB", "required")))));
        stub.add(b, List.of(version("b1", "BBBB", "1.0", "Beta.jar",
                List.of("paper"), List.of("26.2"), List.of())));
        ContentService service = new ContentService(home, stub, NO_HANGAR);
        ContentService.AddPlan plan = service.planAdd(entry, "alpha", null, null);
        ContentService.Fetcher failing = file -> {
            if (file.filename().contains("Beta")) {
                throw new ServerLoaderException("сеть упала");
            }
            return fetcher(temp).fetch(file);
        };

        assertThrows(ServerLoaderException.class,
                () -> service.add(entry, plan, failing, false));
        assertFalse(Files.exists(dir.resolve("plugins/Alpha.jar")));
        assertFalse(Files.exists(dir.resolve("plugins/Beta.jar")));
        assertTrue(ServerManifest.read(dir.resolve(ServerManifest.FILE_NAME)).content().isEmpty());
    }

    @Test
    void optionalDependenciesAlreadyInPlanAreNotListed(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Modrinth.Project b = project("BBBB", "beta", "Beta");
        Stub stub = new Stub(project("AAAA", "alpha", "Alpha"), List.of(
                version("a1", "AAAA", "1.0", "Alpha.jar", List.of("paper"), List.of("26.2"),
                        List.of(dependency("AAAA", "optional"),
                                dependency("BBBB", "required")))));
        stub.add(b, List.of(version("b1", "BBBB", "1.0", "Beta.jar",
                List.of("paper"), List.of("26.2"), List.of(dependency("AAAA", "optional")))));
        ContentService service = new ContentService(home, stub, NO_HANGAR);

        ContentService.AddPlan plan = service.planAdd(entry, "alpha", null, null);

        assertTrue(plan.optional().isEmpty());
        assertEquals(1, plan.dependencies().size());
    }

    @Test
    void hangarAddUsesPlatformSourceAndSha256(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        String sha = "b".repeat(64);
        HangarStub hangar = new HangarStub(hangarProject(), List.of(
                hangarVersion("5.12.3", "Release", "ViaVersion.jar", sha, List.of("26.2"))));
        ContentService service = new ContentService(home, new Stub(project("unused", "unused", "Unused"), List.of()), hangar);

        ContentService.AddPlan plan = service.planAdd(entry, "hangar:ViaVersion", null, null, null, false);

        assertEquals("hangar", plan.project().source());
        assertEquals("PAPER", plan.version().platform());
        assertEquals("plugins/ViaVersion.jar", plan.filePath());
        assertEquals("sha256", plan.file().algorithm());
        ContentService.AddResult result = service.add(entry, plan, fetcher(temp), false);

        ServerManifest.Content content = result.content();
        assertEquals("hangar", content.source());
        assertEquals("PAPER", content.platform());
        assertEquals("sha256", content.hashAlgorithm());
        assertEquals(sha, content.sha512());
        assertTrue(Files.isRegularFile(dir.resolve("plugins/ViaVersion.jar")));
    }

    @Test
    void hangarPrefersReleaseAndRejectsMissingGameVersion(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        HangarStub hangar = new HangarStub(hangarProject(), List.of(
                hangarVersion("5.13.1-SNAPSHOT", "Snapshot", "Snap.jar", "c".repeat(64),
                        List.of("26.2")),
                hangarVersion("5.12.3", "Release", "Release.jar", "d".repeat(64),
                        List.of("26.2"))));
        ContentService service = new ContentService(home, new Stub(project("unused", "unused", "Unused"), List.of()), hangar);

        ContentService.AddPlan plan = service.planAdd(entry, "ViaVersion", "hangar", null, null, false);

        assertEquals("5.12.3", plan.version().versionNumber());
        assertEquals("release", plan.version().versionType());
    }

    @Test
    void hangarIsRefusedForSpigotAndBungeeCord(@TempDir Path temp) throws IOException {
        server(temp, "spigot", "26.2");
        HangarStub hangar = new HangarStub(hangarProject(), List.of(
                hangarVersion("5.12.3", "Release", "ViaVersion.jar", "e".repeat(64),
                        List.of("26.2"))));
        ContentService service = new ContentService(home, new Stub(project("unused", "unused", "Unused"), List.of()), hangar);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.planAdd(entry, "ViaVersion", "hangar", null, null, false));
        assertTrue(error.getMessage().contains("Hangar покрывает"));
    }

    @Test
    void hangarUpdateKeepsSourceAndPlatform(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        HangarStub hangar = new HangarStub(hangarProject(), List.of(
                hangarVersion("5.12.3", "Release", "ViaVersion-1.jar", "f".repeat(64),
                        List.of("26.2"))));
        ContentService service = new ContentService(home, new Stub(project("unused", "unused", "Unused"), List.of()), hangar);
        ContentService.AddPlan plan = service.planAdd(entry, "hangar:ViaVersion", null, null, null, false);
        service.add(entry, plan, fetcher(temp), false);

        hangar.add(hangarProject(), List.of(hangarVersion("5.13.0", "Release",
                "ViaVersion-2.jar", "1".repeat(64), List.of("26.2"))));
        List<ContentService.UpdatePlan> plans = service.planUpdates(entry, null);
        assertTrue(plans.get(0).changed());
        List<ContentService.UpdateResult> results = service.update(entry, plans, fetcher(temp), false);

        assertEquals("5.13.0", results.get(0).content().version());
        assertEquals("hangar", results.get(0).content().source());
        assertEquals("PAPER", results.get(0).content().platform());
        assertTrue(Files.isRegularFile(dir.resolve("plugins/ViaVersion-2.jar")));
        assertFalse(Files.exists(dir.resolve("plugins/ViaVersion-1.jar")));
    }

    @Test
    void parseReferenceUnderstandsPrefixSourceAndUrls() {
        ContentService service = new ContentService(ServerLoaderHome.at(Path.of("/tmp/none")),
                new Stub(project("unused", "unused", "Unused"), List.of()), NO_HANGAR);

        assertEquals(new ContentService.Reference("hangar", "ViaVersion"),
                service.parseReference("hangar:ViaVersion", null));
        assertEquals(new ContentService.Reference("hangar", "ViaVersion"),
                service.parseReference("ViaVersion", "hangar"));
        assertEquals(new ContentService.Reference("modrinth", "luckperms"),
                service.parseReference("luckperms", null));
        assertEquals(new ContentService.Reference("hangar", "ViaVersion"),
                service.parseReference("https://hangar.papermc.io/ViaVersion/ViaVersion", null));
        assertThrows(ServerLoaderException.class,
                () -> service.parseReference("hangar:x", "modrinth"));
    }


    @Test
    void hangarRequiredDependenciesAreResolvedAndPlatformFiltered(@TempDir Path temp)
            throws IOException {
        server(temp, "paper", "26.2");
        Hangar.Project backwards = new Hangar.Project("12", "ViaBackwards", "ViaBackwards",
                "desc", "misc", 10, Map.of("PAPER", List.of("26.2")));
        Hangar.Version backwardsVersion = hangarVersion("1.0.0", "Release", "ViaBackwards.jar",
                "2".repeat(64), List.of("26.2"));
        Hangar.Version root = hangarVersion("5.13.0", "Release", "ViaVersion.jar",
                "3".repeat(64), List.of("26.2"), List.of(
                        new Hangar.Dependency("ViaBackwards", 12, true, "PAPER"),
                        new Hangar.Dependency("OptionalThing", 13, false, "PAPER"),
                        new Hangar.Dependency("ViaVersion", 31, false, "PAPER"),
                        new Hangar.Dependency("VelocityOnly", 14, true, "VELOCITY")));
        HangarStub hangar = new HangarStub(hangarProject(), List.of(root));
        hangar.add(backwards, List.of(backwardsVersion));
        ContentService service = new ContentService(home,
                new Stub(project("unused", "unused", "Unused"), List.of()), hangar);

        ContentService.AddPlan plan = service.planAdd(entry, "hangar:ViaVersion", null, null,
                null, false);

        assertEquals(1, plan.dependencies().size());
        assertEquals("ViaBackwards", plan.dependencies().get(0).project().slug());
        assertEquals("plugins/ViaBackwards.jar",
                plan.target().folder() + "/" + plan.dependencies().get(0).file().filename());
        assertTrue(plan.optional().stream().anyMatch(text -> text.contains("OptionalThing")));
        assertFalse(plan.optional().stream().anyMatch(text -> text.contains("VelocityOnly")));
        assertFalse(plan.optional().stream().anyMatch(text -> text.contains("ViaVersion")));
        ContentService.AddResult result = service.add(entry, plan, fetcher(temp), false);
        assertEquals(2, result.installed().size());
        assertTrue(Files.isRegularFile(dir.resolve("plugins/ViaVersion.jar")));
        assertTrue(Files.isRegularFile(dir.resolve("plugins/ViaBackwards.jar")));
    }

    @Test
    void hangarDependencyFailureRollsBackEverything(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Hangar.Project backwards = new Hangar.Project("12", "ViaBackwards", "ViaBackwards",
                "desc", "misc", 10, Map.of("PAPER", List.of("26.2")));
        Hangar.Version root = hangarVersion("5.13.0", "Release", "ViaVersion.jar",
                "4".repeat(64), List.of("26.2"), List.of(
                        new Hangar.Dependency("ViaBackwards", 12, true, "PAPER")));
        HangarStub hangar = new HangarStub(hangarProject(), List.of(root));
        hangar.add(backwards, List.of(hangarVersion("1.0.0", "Release", "ViaBackwards.jar",
                "5".repeat(64), List.of("26.2"))));
        ContentService service = new ContentService(home,
                new Stub(project("unused", "unused", "Unused"), List.of()), hangar);
        ContentService.Fetcher failing = file -> {
            if (file.filename().equals("ViaBackwards.jar")) {
                throw new ServerLoaderException("сеть упала");
            }
            try {
                Path cached = temp.resolve("fetched").resolve(file.filename());
                Files.createDirectories(cached.getParent());
                Files.writeString(cached, "content-" + file.filename());
                return cached;
            } catch (IOException e) {
                throw new ServerLoaderException("тест не смог подготовить файл", e);
            }
        };
        ContentService.AddPlan plan = service.planAdd(entry, "hangar:ViaVersion", null, null,
                null, false);

        assertThrows(ServerLoaderException.class, () -> service.add(entry, plan, failing, false));
        assertFalse(Files.exists(dir.resolve("plugins/ViaVersion.jar")));
        assertFalse(Files.exists(dir.resolve("plugins/ViaBackwards.jar")));
        assertTrue(entry.manifest().content().isEmpty());
    }

    @Test
    void hangarNoDepsSkipsRequiredDependencies(@TempDir Path temp) throws IOException {
        server(temp, "paper", "26.2");
        Hangar.Version root = hangarVersion("5.13.0", "Release", "ViaVersion.jar",
                "6".repeat(64), List.of("26.2"), List.of(
                        new Hangar.Dependency("Missing", 99, true, "PAPER")));
        HangarStub hangar = new HangarStub(hangarProject(), List.of(root));
        ContentService service = new ContentService(home,
                new Stub(project("unused", "unused", "Unused"), List.of()), hangar);

        ContentService.AddPlan plan = service.planAdd(entry, "hangar:ViaVersion", null, null,
                null, true);

        assertTrue(plan.dependencies().isEmpty());
    }
}

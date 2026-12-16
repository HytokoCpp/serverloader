package io.serverloader.backup;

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
import io.serverloader.server.Worlds;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackupServiceTest {

    private ServerLoaderHome home;
    private Path dir;
    private ServerManifest manifest;
    private ServerRegistry.Entry entry;

    private void makeServer(Path temp) throws IOException {
        home = ServerLoaderHome.at(temp.resolve("home"));
        dir = home.serversDir().resolve("surv");
        Files.createDirectories(dir.resolve("world/region"));
        Files.createDirectories(dir.resolve("plugins"));
        Files.createDirectories(dir.resolve("mods"));
        Files.createDirectories(dir.resolve("logs"));
        Files.createDirectories(dir.resolve("cache"));
        Files.createDirectories(dir.resolve("libraries/lib"));
        Files.createDirectories(dir.resolve("versions/26.4"));
        Files.createDirectories(dir.resolve("crash-reports"));
        manifest = ServerManifest.create("surv", "paper", "26.4", "70", "server.jar",
                "none", "", Profile.ofMemory(Memory.DEFAULT));
        manifest.write(dir.resolve(ServerManifest.FILE_NAME));
        Files.writeString(dir.resolve("server.jar"), "jar");
        Files.writeString(dir.resolve("world/level.dat"), "before");
        Files.writeString(dir.resolve("world/region/r.0.0.mca"), "region");
        Files.writeString(dir.resolve("server.properties"), "server-port=25565\n");
        Files.writeString(dir.resolve("plugins/essentials.jar"), "plugin");
        Files.writeString(dir.resolve("mods/example.jar"), "mod");
        Files.writeString(dir.resolve("logs/latest.log"), "startup");
        Files.writeString(dir.resolve("cache/blob"), "cache");
        Files.writeString(dir.resolve("libraries/lib/a.jar"), "lib");
        Files.writeString(dir.resolve("versions/26.4/server-26.4.jar"), "version");
        Files.writeString(dir.resolve("crash-reports/crash.txt"), "crash");
        Files.writeString(dir.resolve(".hidden"), "hidden");
        entry = new ServerRegistry.Entry("surv", ServerLayout.of(dir), manifest);
    }

    private Set<String> zipEntries(Path archive) throws IOException {
        Set<String> names = new HashSet<>();
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            zip.entries().asIterator().forEachRemaining(entry -> names.add(entry.getName()));
        }
        return names;
    }

    private List<String> listing(Path parent) throws IOException {
        try (Stream<Path> entries = Files.list(parent)) {
            return entries.map(file -> file.getFileName().toString())
                    .collect(Collectors.toList());
        }
    }

    @Test
    void archiveContainsWorldConfigsPluginsAndModsOnly(@TempDir Path temp) throws IOException {
        makeServer(temp);
        BackupService service = new BackupService(home);

        BackupService.CreateResult result = service.create(entry, 5, null);
        BackupManifest backup = result.summary().manifest();

        assertTrue(Files.isRegularFile(result.summary().archive()));
        assertEquals(5, backup.files());
        assertEquals("paper", backup.coreId());
        assertEquals("26.4", backup.version());
        assertEquals("default", backup.profileName());
        Set<String> names = zipEntries(result.summary().archive());
        assertTrue(names.contains(BackupManifest.FILE_NAME));
        assertTrue(names.contains("world/level.dat"));
        assertTrue(names.contains("world/region/r.0.0.mca"));
        assertTrue(names.contains("server.properties"));
        assertTrue(names.contains("plugins/essentials.jar"));
        assertTrue(names.contains("mods/example.jar"));
        assertFalse(names.stream().anyMatch(name -> name.startsWith("logs/")), "логи не в бэкапе");
        assertFalse(names.stream().anyMatch(name -> name.startsWith("cache/")), "кэш не в бэкапе");
        assertFalse(names.stream().anyMatch(name -> name.startsWith("libraries/")));
        assertFalse(names.contains("server.jar"), "jar ядра не в бэкапе");
        assertFalse(names.contains(ServerManifest.FILE_NAME), "server.json не в бэкапе");
        assertFalse(names.contains(".hidden"));
    }

    @Test
    void restoreBringsWorldBackAndKeepsRuntime(@TempDir Path temp) throws IOException {
        makeServer(temp);
        BackupService service = new BackupService(home);
        BackupService.CreateResult created = service.create(entry, 5, null);

        Files.writeString(dir.resolve("world/level.dat"), "corrupted");
        Files.writeString(dir.resolve("world/region/r.0.0.mca"), "corrupted");
        Files.writeString(dir.resolve("logs/latest.log"), "startup\nmore");
        Files.writeString(dir.resolve("server.jar"), "new jar");

        BackupService.RestoreResult restored = service.restore(entry, created.summary().archive(), null);

        assertEquals("before", Files.readString(dir.resolve("world/level.dat")));
        assertEquals("region", Files.readString(dir.resolve("world/region/r.0.0.mca")));
        assertEquals("startup\nmore", Files.readString(dir.resolve("logs/latest.log")),
                "логи остаются от текущего сервера");
        assertEquals("new jar", Files.readString(dir.resolve("server.jar")),
                "jar ядра не подменяется бэкапом");
        assertTrue(Files.isRegularFile(dir.resolve(ServerManifest.FILE_NAME)));
        assertTrue(Files.isRegularFile(restored.preRestore()), "текущее состояние сохранено отдельно");
        assertEquals(5, restored.files());
        assertEquals(List.of("surv"), listing(dir.getParent()), "временных папок не осталось");
    }

    @Test
    void keepTrimsOldestArchives(@TempDir Path temp) throws IOException {
        makeServer(temp);
        BackupService service = new BackupService(home);

        for (int i = 0; i < 6; i++) {
            service.create(entry, 2, null);
        }

        List<BackupService.Summary> summaries = service.list("surv");
        assertEquals(2, summaries.size());
        assertEquals(2, listing(service.backupsDir("surv")).size());
    }

    @Test
    void restoreRefusesRunningServer(@TempDir Path temp) throws Exception {
        makeServer(temp);
        BackupService service = new BackupService(home);
        BackupService.CreateResult created = service.create(entry, 5, null);

        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        Path classes = Path.of(SleepMain.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI());
        Process process = new ProcessBuilder(java.toString(),
                "-Dserverloader.test.dir=" + dir.toAbsolutePath(),
                "-cp", classes.toString(),
                SleepMain.class.getName(), "20000").start();
        try {
            String command = process.info().commandLine().orElse("");
            new RunningInfo(process.pid(), "default", "server.jar", Instant.now(), command)
                    .write(ServerLayout.of(dir));
            assertTrue(io.serverloader.run.ProcessControl.isRunning(ServerLayout.of(dir)),
                    "pid-файл должен указывать на живой процесс: " + command);

            ServerLoaderException error = assertThrows(ServerLoaderException.class,
                    () -> service.restore(entry, created.summary().archive(), null));
            assertTrue(error.getMessage().contains("запущен"));
        } finally {
            process.destroyForcibly();
            process.waitFor();
            RunningInfo.clear(ServerLayout.of(dir));
        }
    }

    @Test
    void restoreWorldReplacesOnlyThatWorldAndKeepsOthers(@TempDir Path temp) throws IOException {
        makeServer(temp);
        Files.createDirectories(dir.resolve("world_nether"));
        Files.writeString(dir.resolve("world_nether/level.dat"), "nether");
        BackupService service = new BackupService(home);
        Worlds.World world = Worlds.find(entry, "world");
        BackupService.CreateResult backup = service.createWorld(entry, world, 5, null);

        Files.writeString(dir.resolve("world/level.dat"), "corrupted");
        Files.delete(dir.resolve("world/region/r.0.0.mca"));
        Files.writeString(dir.resolve("world/junk"), "junk");

        BackupService.WorldRestoreResult result = service.restoreWorld(entry, world,
                backup.summary().archive(), null);

        assertEquals("before", Files.readString(dir.resolve("world/level.dat")));
        assertEquals("region", Files.readString(dir.resolve("world/region/r.0.0.mca")));
        assertFalse(Files.exists(dir.resolve("world/junk")));
        assertEquals("nether", Files.readString(dir.resolve("world_nether/level.dat")));
        assertTrue(Files.isRegularFile(result.preRestore()),
                "текущий мир сохранён отдельным архивом");
        assertEquals(2, result.files());
        assertEquals(List.of("surv"), listing(dir.getParent()), "временных папок не осталось");
    }

    @Test
    void worldBackupKeepTrimsOldestArchives(@TempDir Path temp) throws IOException {
        makeServer(temp);
        BackupService service = new BackupService(home);
        Worlds.World world = Worlds.find(entry, "world");

        for (int i = 0; i < 6; i++) {
            service.createWorld(entry, world, 2, null);
        }

        assertEquals(2, listing(service.worldBackupsDir("surv", world.name())).size());
        assertTrue(service.list("surv").isEmpty(), "серверные бэкапы не затрагиваются");
    }

    @Test
    void restoreWorldRefusesArchiveFromAnotherKindOfBackup(@TempDir Path temp) throws IOException {
        makeServer(temp);
        BackupService service = new BackupService(home);
        Worlds.World world = Worlds.find(entry, "world");
        BackupService.CreateResult whole = service.create(entry, 5, null);

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.restoreWorld(entry, world, whole.summary().archive(), null));

        assertTrue(error.getMessage().contains("не является бэкапом мира")
                || error.getMessage().contains("манифесте"));
        assertEquals("before", Files.readString(dir.resolve("world/level.dat")));
    }

    @Test
    void restoreWorldRefusesBrokenArchive(@TempDir Path temp) throws IOException {
        makeServer(temp);
        BackupService service = new BackupService(home);
        Worlds.World world = Worlds.find(entry, "world");
        Path broken = temp.resolve("broken.zip");
        Files.writeString(broken, "not a zip");

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> service.restoreWorld(entry, world, broken, null));
        assertTrue(error.getMessage().contains(BackupManifest.FILE_NAME));
        assertEquals("before", Files.readString(dir.resolve("world/level.dat")));
    }

    @Test
    void restoreWorldRefusesRunningServer(@TempDir Path temp) throws Exception {
        makeServer(temp);
        BackupService service = new BackupService(home);
        Worlds.World world = Worlds.find(entry, "world");
        BackupService.CreateResult backup = service.createWorld(entry, world, 5, null);

        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        Path classes = Path.of(SleepMain.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI());
        Process process = new ProcessBuilder(java.toString(),
                "-Dserverloader.test.dir=" + dir.toAbsolutePath(),
                "-cp", classes.toString(),
                SleepMain.class.getName(), "20000").start();
        try {
            String command = process.info().commandLine().orElse("");
            new RunningInfo(process.pid(), "default", "server.jar", Instant.now(), command)
                    .write(ServerLayout.of(dir));

            ServerLoaderException error = assertThrows(ServerLoaderException.class,
                    () -> service.restoreWorld(entry, world, backup.summary().archive(), null));
            assertTrue(error.getMessage().contains("запущен"));
        } finally {
            process.destroyForcibly();
            process.waitFor();
            RunningInfo.clear(ServerLayout.of(dir));
        }
    }

    @Test
    void worldBackupContainsOnlyThatWorldAndStaysOutOfServerBackups(@TempDir Path temp)
            throws IOException {
        makeServer(temp);
        Files.createDirectories(dir.resolve("world_nether"));
        Files.writeString(dir.resolve("world_nether/level.dat"), "nether");
        BackupService service = new BackupService(home);
        Worlds.World world = Worlds.find(entry, "world");

        BackupService.CreateResult result = service.createWorld(entry, world, 5, null);

        assertTrue(result.summary().archive().toString().replace('\\', '/')
                .contains("backups/surv/worlds/world/"));
        Set<String> entries = zipEntries(result.summary().archive());
        assertTrue(entries.contains("world/level.dat"));
        assertTrue(entries.contains("world/region/r.0.0.mca"));
        assertFalse(entries.contains("world_nether/level.dat"));
        assertFalse(entries.contains("plugins/essentials.jar"));
        assertTrue(service.list("surv").isEmpty());
    }
}

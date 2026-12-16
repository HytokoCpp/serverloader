package io.serverloader.backup;

import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.run.ProcessControl;
import io.serverloader.server.Profile;
import io.serverloader.server.ServerLayout;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import io.serverloader.server.Worlds;
import io.serverloader.util.AtomicFiles;
import io.serverloader.util.Json;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Бэкапы папки сервера: один zip с миром, конфигами, плагинами и модами. Потоковое чтение и
 * запись (файл целиком в память не читается), манифест с sha256 внутри архива, восстановление
 * через временную папку и атомарную подмену. Перед подменой текущее состояние сохраняется
 * отдельным бэкапом.
 */
public final class BackupService {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);
    private static final int BUFFER = 64 * 1024;

    public interface Progress {
        void onProgress(long copiedBytes, long totalBytes);
    }

    public record Summary(Path archive, long archiveBytes, BackupManifest manifest) {
    }

    public record CreateResult(Summary summary, List<Path> pruned, Duration elapsed) {
    }

    public record RestoreResult(BackupManifest manifest, Path preRestore, int files, long bytes) {
    }

    public record WorldRestoreResult(BackupManifest manifest, Path preRestore, Path world,
                                     int files, long bytes) {
    }

    private final ServerLoaderHome home;

    public BackupService(ServerLoaderHome home) {
        this.home = home;
    }

    public Path backupsDir(String serverName) {
        return home.root().resolve("backups").resolve(serverName);
    }

    public CreateResult create(ServerRegistry.Entry entry, int keep, Progress progress) {
        return createArchive(entry, keep, progress, files(entry.layout().dir()),
                backupsDir(entry.name()), null);
    }

    /** Бэкап одного мира: тот же zip-формат, но отдельная папка, чтобы не попасть в restore сервера. */
    public CreateResult createWorld(ServerRegistry.Entry entry, Worlds.World world, int keep,
                                    Progress progress) {
        Path root = entry.layout().dir();
        Path worldDir = world.dir().toAbsolutePath().normalize();
        if (!worldDir.startsWith(root.toAbsolutePath().normalize())) {
            throw new ServerLoaderException("Мир " + world.name() + " вне папки сервера");
        }
        List<Path> worldFiles = files(root).stream()
                .filter(file -> file.toAbsolutePath().normalize().startsWith(worldDir))
                .toList();
        if (worldFiles.isEmpty()) {
            throw new ServerLoaderException("В мире " + world.name() + " нет файлов для бэкапа");
        }
        return createArchive(entry, keep, progress, worldFiles,
                worldBackupsDir(entry.name(), world.name()), safeName(world.name()));
    }

    public Path worldBackupsDir(String serverName, String worldName) {
        return backupsDir(serverName).resolve("worlds").resolve(safeName(worldName));
    }

    private static String safeName(String name) {
        String safe = name.replace('\\', '-').replace('/', '-')
                .replaceAll("[^A-Za-z0-9._-]", "_");
        return safe.isBlank() || safe.equals(".") || safe.equals("..") ? "world" : safe;
    }

    private CreateResult createArchive(ServerRegistry.Entry entry, int keep, Progress progress,
                                       List<Path> files, Path backups, String suffix) {
        long started = System.nanoTime();
        ServerLayout layout = entry.layout();
        Path dir = layout.dir();
        Instant created = Instant.now();
        String stamp = STAMP.format(created);
        long total = totalBytes(files, dir);
        ServerManifest manifest = entry.manifest();
        String hash = contentHash(files, dir);
        BackupManifest backup = new BackupManifest(
                BackupManifest.CURRENT_SCHEMA,
                entry.name(),
                created,
                manifest == null || manifest.core() == null ? null : manifest.core().id(),
                manifest == null || manifest.core() == null ? null : manifest.core().version(),
                manifest == null || manifest.core() == null ? null : manifest.core().build(),
                manifest == null ? null : manifest.defaultProfile(),
                manifest == null ? null : manifest.profile(null),
                files.size(),
                total,
                hash);

        try {
            Files.createDirectories(backups);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось создать " + backups + ": " + e.getMessage(), e);
        }
        String name = stamp + (suffix == null ? "" : "-" + suffix);
        Path archive = backups.resolve(name + ".zip");
        int number = 1;
        while (Files.exists(archive)) {
            archive = backups.resolve(name + "-" + number++ + ".zip");
        }
        Path temp = backups.resolve("." + archive.getFileName() + ".tmp-" + ProcessHandle.current().pid()
                + "-" + System.nanoTime());
        try {
            writeArchive(archive, temp, backup, files, dir, total, progress);
        } catch (IOException e) {
            deleteTreeQuietly(temp);
            throw new ServerLoaderException("Не удалось собрать бэкап " + archive + ": " + e.getMessage(), e);
        }
        List<Path> pruned = keep > 0 ? prune(backups, keep) : List.of();
        long size;
        try {
            size = Files.size(archive);
        } catch (IOException e) {
            size = -1;
        }
        Summary summary = new Summary(archive, size, backup);
        return new CreateResult(summary, pruned, Duration.ofNanos(System.nanoTime() - started));
    }

    public List<Summary> list(String serverName) {
        Path backups = backupsDir(serverName);
        if (!Files.isDirectory(backups)) {
            return List.of();
        }
        List<Path> archives = new ArrayList<>();
        try (Stream<Path> entries = Files.list(backups)) {
            entries.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".zip"))
                    .filter(file -> !file.getFileName().toString().startsWith("."))
                    .forEach(archives::add);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + backups + ": " + e.getMessage(), e);
        }
        archives.sort(Comparator.comparing((Path file) -> file.getFileName().toString()).reversed());
        List<Summary> summaries = new ArrayList<>();
        for (Path archive : archives) {
            long size;
            try {
                size = Files.size(archive);
            } catch (IOException e) {
                size = -1;
            }
            summaries.add(new Summary(archive, size, readManifest(archive)));
        }
        return summaries;
    }

    public RestoreResult restore(ServerRegistry.Entry entry, Path archive, Progress progress) {
        ServerLayout layout = entry.layout();
        if (ProcessControl.isRunning(layout)) {
            throw new ServerLoaderException("Сервер " + entry.name() + " запущен — остановите его перед"
                    + " восстановлением (serverloader stop " + entry.name() + ")");
        }
        if (!Files.isRegularFile(archive)) {
            throw new ServerLoaderException("Файл бэкапа не найден: " + archive);
        }
        BackupManifest backup = readManifest(archive);
        if (backup == null) {
            throw new ServerLoaderException("В архиве нет " + BackupManifest.FILE_NAME + ": " + archive);
        }
        Path dir = layout.dir();
        Path parent = dir.getParent();
        if (parent == null) {
            throw new ServerLoaderException("Не удалось получить родительскую папку " + dir);
        }
        String stamp = STAMP.format(Instant.now());
        Path temp = parent.resolve("." + dir.getFileName() + ".restore-" + stamp + "-" + System.nanoTime());
        try {
            extract(archive, temp, backup, progress);
        } catch (IOException e) {
            deleteTreeQuietly(temp);
            throw new ServerLoaderException("Не удалось развернуть бэкап " + archive + ": " + e.getMessage(), e);
        }
        CreateResult previous = create(entry, 0, null);
        Path old = parent.resolve("." + dir.getFileName() + ".old-" + stamp);
        try {
            AtomicFiles.move(dir, old);
            AtomicFiles.move(temp, dir);
        } catch (IOException e) {
            try {
                if (!Files.exists(dir) && Files.isDirectory(old)) {
                    AtomicFiles.move(old, dir);
                }
            } catch (IOException ignored) {
                // ниже сообщаем исходную ошибку, старая папка осталась рядом
            }
            deleteTreeQuietly(temp);
            throw new ServerLoaderException("Не удалось подменить папку сервера " + dir + ": " + e.getMessage()
                    + "\nБэкап перед подменой: " + previous.summary().archive(), e);
        }
        try {
            preserve(old, dir);
            deleteTree(old);
        } catch (IOException e) {
            throw new ServerLoaderException("Мир восстановлен, но не удалось убрать старую папку " + old
                    + ": " + e.getMessage(), e);
        }
        return new RestoreResult(backup, previous.summary().archive(), backup.files(), backup.bytes());
    }

    /** Восстановление одного мира: текущий мир сохраняется отдельным архивом перед подменой. */
    public WorldRestoreResult restoreWorld(ServerRegistry.Entry entry, Worlds.World world,
                                           Path archive, Progress progress) {
        ServerLayout layout = entry.layout();
        if (ProcessControl.isRunning(layout)) {
            throw new ServerLoaderException("Сервер " + entry.name() + " запущен — остановите его перед"
                    + " восстановлением мира (serverloader stop " + entry.name() + ")");
        }
        if (!Files.isRegularFile(archive)) {
            throw new ServerLoaderException("Файл бэкапа не найден: " + archive);
        }
        BackupManifest backup = readManifest(archive);
        if (backup == null) {
            throw new ServerLoaderException("В архиве нет " + BackupManifest.FILE_NAME + ": " + archive);
        }
        Path root = layout.dir().toAbsolutePath().normalize();
        Path worldDir = world.dir().toAbsolutePath().normalize();
        if (!worldDir.startsWith(root)) {
            throw new ServerLoaderException("Мир " + world.name() + " вне папки сервера");
        }
        if (Files.isSymbolicLink(worldDir)) {
            throw new ServerLoaderException("Мир " + world.name() + " — символическая ссылка;"
                    + " восстановление не поддерживается");
        }
        Path parent = worldDir.getParent();
        if (parent == null) {
            throw new ServerLoaderException("Не удалось получить родительскую папку " + worldDir);
        }
        String stamp = STAMP.format(Instant.now());
        Path temp = parent.resolve("." + worldDir.getFileName() + ".restore-" + stamp
                + "-" + System.nanoTime());
        try {
            extractWorld(archive, temp, world, backup, progress);
        } catch (IOException e) {
            deleteTreeQuietly(temp);
            throw new ServerLoaderException("Не удалось развернуть мир " + world.name()
                    + " из " + archive + ": " + e.getMessage(), e);
        }
        CreateResult previous;
        try {
            previous = createWorld(entry, world, 0, null);
        } catch (RuntimeException e) {
            deleteTreeQuietly(temp);
            throw new ServerLoaderException("Мир не изменён: не удалось сохранить текущую версию: "
                    + e.getMessage(), e);
        }
        Path old = parent.resolve("." + worldDir.getFileName() + ".old-" + stamp);
        try {
            AtomicFiles.move(worldDir, old);
            AtomicFiles.move(temp, worldDir);
        } catch (IOException e) {
            try {
                if (!Files.exists(worldDir) && Files.isDirectory(old)) {
                    AtomicFiles.move(old, worldDir);
                }
            } catch (IOException ignored) {
                // ниже сообщаем исходную ошибку
            }
            deleteTreeQuietly(temp);
            throw new ServerLoaderException("Не удалось подменить папку мира " + worldDir + ": "
                    + e.getMessage() + "\nБэкап перед подменой: "
                    + previous.summary().archive(), e);
        }
        try {
            deleteTree(old);
        } catch (IOException e) {
            throw new ServerLoaderException("Мир " + world.name() + " восстановлен, но не удалось"
                    + " убрать старую папку " + old + ": " + e.getMessage(), e);
        }
        return new WorldRestoreResult(backup, previous.summary().archive(), worldDir,
                backup.files(), backup.bytes());
    }

    private void extractWorld(Path archive, Path temp, Worlds.World world, BackupManifest manifest,
                              Progress progress) throws IOException {
        String prefix = world.name().replace('\\', '/') + "/";
        MessageDigest digest = sha256();
        long bytes = 0;
        int files = 0;
        boolean levelDat = false;
        Files.createDirectories(temp);
        byte[] buffer = new byte[BUFFER];
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || name.equals(BackupManifest.FILE_NAME)
                        || !name.startsWith(prefix)) {
                    continue;
                }
                relativeEntry(name);
                String relative = name.substring(prefix.length());
                if (relative.equals("level.dat")) {
                    levelDat = true;
                }
                Path target = temp.resolve(relative).normalize();
                if (!target.startsWith(temp)) {
                    throw new IOException("путь в архиве выходит из папки мира: " + name);
                }
                Files.createDirectories(target.getParent());
                digest.update(name.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                long since = System.nanoTime();
                try (InputStream in = zip.getInputStream(entry);
                     OutputStream out = Files.newOutputStream(target)) {
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                        digest.update(buffer, 0, read);
                        bytes += read;
                        if (progress != null && System.nanoTime() - since > 200_000_000L) {
                            progress.onProgress(bytes, manifest.bytes());
                            since = System.nanoTime();
                        }
                    }
                }
                files++;
            }
        }
        if (files == 0) {
            throw new IOException("архив не содержит файлов мира " + world.name());
        }
        if (Worlds.TYPE_OVERWORLD.equals(world.type()) && !levelDat) {
            throw new IOException("архив не содержит " + prefix + "level.dat — это не бэкап"
                    + " мира " + world.name());
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        if (manifest.sha256() == null || !actual.equalsIgnoreCase(manifest.sha256())) {
            throw new IOException("sha256 не совпал: архив не является бэкапом мира "
                    + world.name() + " или повреждён");
        }
        if (files != manifest.files() || bytes != manifest.bytes()) {
            throw new IOException("в архиве " + files + " файлов и " + bytes + " байт мира "
                    + world.name() + ", а в манифесте " + manifest.files() + " и "
                    + manifest.bytes());
        }
        if (progress != null) {
            progress.onProgress(bytes, manifest.bytes());
        }
    }

    private void writeArchive(Path archive, Path temp, BackupManifest manifest, List<Path> files,
                              Path dir, long total, Progress progress) throws IOException {
        MessageDigest digest = sha256();
        long copied = 0;
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(temp))) {
            out.putNextEntry(new ZipEntry(BackupManifest.FILE_NAME));
            out.write((Json.pretty(manifest.toJson()) + "\n").getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            byte[] buffer = new byte[BUFFER];
            for (Path file : files) {
                String relative = relative(dir, file);
                digest.update(relative.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                out.putNextEntry(new ZipEntry(relative));
                long since = System.nanoTime();
                try (InputStream in = Files.newInputStream(file)) {
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                        digest.update(buffer, 0, read);
                        copied += read;
                        if (progress != null && System.nanoTime() - since > 200_000_000L) {
                            progress.onProgress(copied, total);
                            since = System.nanoTime();
                        }
                    }
                }
                out.closeEntry();
            }
            out.finish();
        }
        if (progress != null) {
            progress.onProgress(total, total);
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        if (!actual.equalsIgnoreCase(manifest.sha256())) {
            throw new IOException("содержимое изменилось во время сборки архива");
        }
        AtomicFiles.move(temp, archive);
    }

    private void extract(Path archive, Path temp, BackupManifest manifest, Progress progress)
            throws IOException {
        MessageDigest digest = sha256();
        long bytes = 0;
        int files = 0;
        Files.createDirectories(temp);
        byte[] buffer = new byte[BUFFER];
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || name.equals(BackupManifest.FILE_NAME)
                        || BackupFilter.excluded(name)) {
                    continue;
                }
                relativeEntry(name);
                Path target = temp.resolve(name).normalize();
                if (!target.startsWith(temp)) {
                    throw new IOException("путь в архиве выходит из папки: " + name);
                }
                Files.createDirectories(target.getParent());
                digest.update(name.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                long since = System.nanoTime();
                try (InputStream in = zip.getInputStream(entry);
                     OutputStream out = Files.newOutputStream(target)) {
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                        digest.update(buffer, 0, read);
                        bytes += read;
                        if (progress != null && System.nanoTime() - since > 200_000_000L) {
                            progress.onProgress(bytes, manifest.bytes());
                            since = System.nanoTime();
                        }
                    }
                }
                files++;
            }
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        if (manifest.sha256() == null || !actual.equalsIgnoreCase(manifest.sha256())) {
            throw new IOException("sha256 не совпал: архив повреждён или собран другой версией");
        }
        if (files != manifest.files() || bytes != manifest.bytes()) {
            throw new IOException("в архиве " + files + " файлов и " + bytes + " байт,"
                    + " а в манифесте " + manifest.files() + " и " + manifest.bytes());
        }
        if (progress != null) {
            progress.onProgress(bytes, manifest.bytes());
        }
    }

    private void preserve(Path old, Path dir) throws IOException {
        try (Stream<Path> entries = Files.list(old)) {
            for (Path child : entries.toList()) {
                String name = child.getFileName().toString();
                if (!BackupFilter.excluded(name)) {
                    continue;
                }
                Path target = dir.resolve(name);
                if (!Files.exists(target)) {
                    Files.move(child, target);
                }
            }
        }
    }

    private List<Path> prune(Path backups, int keep) {
        List<Path> archives = new ArrayList<>();
        try (Stream<Path> entries = Files.list(backups)) {
            entries.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".zip"))
                    .filter(file -> !file.getFileName().toString().startsWith("."))
                    .forEach(archives::add);
        } catch (IOException e) {
            return List.of();
        }
        archives.sort(Comparator.comparing((Path file) -> file.getFileName().toString()));
        List<Path> removed = new ArrayList<>();
        while (archives.size() > keep) {
            Path oldest = archives.remove(0);
            try {
                Files.deleteIfExists(oldest);
                removed.add(oldest);
            } catch (IOException e) {
                break;
            }
        }
        return removed;
    }

    private List<Path> files(Path dir) {
        List<Path> files = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return files;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.filter(Files::isRegularFile)
                    .filter(file -> !BackupFilter.excluded(relative(dir, file)))
                    .forEach(files::add);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + dir + ": " + e.getMessage(), e);
        }
        files.sort(Comparator.comparing(file -> relative(dir, file)));
        return files;
    }

    private long totalBytes(List<Path> files, Path dir) {
        long total = 0;
        for (Path file : files) {
            try {
                total += Files.size(file);
            } catch (IOException e) {
                throw new ServerLoaderException("Не удалось узнать размер " + file + ": " + e.getMessage(), e);
            }
        }
        return total;
    }

    private String contentHash(List<Path> files, Path dir) {
        MessageDigest digest = sha256();
        byte[] buffer = new byte[BUFFER];
        for (Path file : files) {
            digest.update(relative(dir, file).getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            try (InputStream in = Files.newInputStream(file)) {
                int read;
                while ((read = in.read(buffer)) > 0) {
                    digest.update(buffer, 0, read);
                }
            } catch (IOException e) {
                throw new ServerLoaderException("Не удалось прочитать " + file + ": " + e.getMessage(), e);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private BackupManifest readManifest(Path archive) {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            ZipEntry entry = zip.getEntry(BackupManifest.FILE_NAME);
            if (entry == null) {
                return null;
            }
            JsonObject json = Json.parse(new String(zip.getInputStream(entry).readAllBytes(),
                    StandardCharsets.UTF_8));
            return BackupManifest.fromJson(json);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void relativeEntry(String name) throws IOException {
        if (name.startsWith("/") || name.startsWith("\\") || name.contains(":")
                || name.contains("..")) {
            throw new IOException("подозрительный путь в архиве: " + name);
        }
    }

    private static String relative(Path dir, Path file) {
        return dir.relativize(file).toString().replace('\\', '/');
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 недоступен", e);
        }
    }

    private static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            for (Path item : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(item);
            }
        }
    }

    private static void deleteTreeQuietly(Path path) {
        try {
            deleteTree(path);
        } catch (IOException ignored) {
            // временная папка могла остаться: она скрыта и не попадёт в следующий бэкап
        }
    }
}

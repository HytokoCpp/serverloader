package io.serverloader.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;

/**
 * Распаковка архивов JDK без внешних утилит (tar на Windows может отсутствовать).
 * Симлинки в tar раскрываются как обычные файлы-ссылки, права доступа сохраняются,
 * а бинарники в bin/ принудительно получают +x.
 */
public final class ArchiveExtractor {

    private ArchiveExtractor() {
    }

    public static void extract(Path archive, Path targetDir) throws IOException {
        Files.createDirectories(targetDir);
        String name = archive.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".zip")) {
            extractZip(archive, targetDir);
        } else if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
            extractTarGz(archive, targetDir);
        } else {
            throw new IOException("Неизвестный формат архива: " + archive.getFileName());
        }
        makeBinExecutable(targetDir);
    }

    private static void extractZip(Path archive, Path targetDir) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                Path target = safeResolve(targetDir, entry.getName());
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(zip, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void extractTarGz(Path archive, Path targetDir) throws IOException {
        try (InputStream file = Files.newInputStream(archive);
             GzipCompressorInputStream gzip = new GzipCompressorInputStream(file);
             TarArchiveInputStream tar = new TarArchiveInputStream(gzip)) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextEntry()) != null) {
                Path target = safeResolve(targetDir, entry.getName());
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                    continue;
                }
                if (entry.isSymbolicLink()) {
                    Files.createDirectories(target.getParent());
                    Path linkTarget = Path.of(entry.getLinkName());
                    if (Files.exists(target)) {
                        Files.delete(target);
                    }
                    Files.createSymbolicLink(target, Files.exists(linkTarget) ? linkTarget : Path.of(entry.getLinkName()));
                    continue;
                }
                Files.createDirectories(target.getParent());
                Files.copy(tar, target, StandardCopyOption.REPLACE_EXISTING);
                applyMode(target, entry.getMode());
            }
        }
    }

    private static void applyMode(Path file, int mode) {
        try {
            Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
            if ((mode & 0400) != 0) {
                permissions.add(PosixFilePermission.OWNER_READ);
            }
            if ((mode & 0200) != 0) {
                permissions.add(PosixFilePermission.OWNER_WRITE);
            }
            if ((mode & 0100) != 0) {
                permissions.add(PosixFilePermission.OWNER_EXECUTE);
            }
            if ((mode & 0040) != 0) {
                permissions.add(PosixFilePermission.GROUP_READ);
            }
            if ((mode & 0010) != 0) {
                permissions.add(PosixFilePermission.GROUP_EXECUTE);
            }
            if ((mode & 0004) != 0) {
                permissions.add(PosixFilePermission.OTHERS_READ);
            }
            if ((mode & 0001) != 0) {
                permissions.add(PosixFilePermission.OTHERS_EXECUTE);
            }
            if (!permissions.isEmpty()) {
                Files.setPosixFilePermissions(file, permissions);
            }
        } catch (UnsupportedOperationException | IOException ignored) {
            // на Windows POSIX-прав нет, там исполняемость определяется расширением .exe
        }
    }

    private static void makeBinExecutable(Path root) throws IOException {
        Path bin = root.resolve("bin");
        if (!Files.isDirectory(bin)) {
            return;
        }
        try (var entries = Files.list(bin)) {
            entries.filter(Files::isRegularFile).forEach(file -> {
                try {
                    Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(file);
                    if (permissions.add(PosixFilePermission.OWNER_EXECUTE)) {
                        Files.setPosixFilePermissions(file, permissions);
                    }
                } catch (UnsupportedOperationException | IOException ignored) {
                    // не POSIX-файловая система
                }
            });
        }
    }

    private static Path safeResolve(Path root, String entryName) throws IOException {
        String normalized = entryName.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains("..")) {
            throw new IOException("Архив содержит небезопасный путь: " + entryName);
        }
        return root.resolve(normalized).normalize();
    }
}

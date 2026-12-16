package io.serverloader.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Атомарная запись: файл сначала целиком пишется во временный файл рядом, потом подменяет цель одним move.
 * Так полузаписанный server.jar или server.json не появится, даже если процесс убьют посередине.
 */
public final class AtomicFiles {

    private AtomicFiles() {
    }

    public static void writeString(Path target, String content) throws IOException {
        Path absolute = target.toAbsolutePath();
        Files.createDirectories(parentOf(absolute));
        Path temp = createTempSibling(absolute);
        try {
            Files.writeString(temp, content, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            move(temp, absolute);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static void writeBytes(Path target, byte[] content) throws IOException {
        Path absolute = target.toAbsolutePath();
        Files.createDirectories(parentOf(absolute));
        Path temp = createTempSibling(absolute);
        try {
            Files.write(temp, content, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
            move(temp, absolute);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static void copy(Path source, Path target) throws IOException {
        Path absolute = target.toAbsolutePath();
        Files.createDirectories(parentOf(absolute));
        Path temp = createTempSibling(absolute);
        try {
            try (InputStream in = Files.newInputStream(source);
                 OutputStream out = Files.newOutputStream(temp, StandardOpenOption.CREATE,
                         StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                in.transferTo(out);
            }
            move(temp, absolute);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Подменяет цель файлом-источником; источник должен быть на той же файловой системе. */
    public static void move(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static Path createTempSibling(Path target) {
        Path parent = parentOf(target.toAbsolutePath());
        String name = target.getFileName().toString();
        return parent.resolve("." + name + ".tmp-" + ProcessHandle.current().pid() + "-" + System.nanoTime());
    }

    private static Path parentOf(Path path) {
        Path parent = path.getParent();
        return parent != null ? parent : Path.of(".");
    }
}

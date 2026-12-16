package io.serverloader.server;

import com.google.gson.JsonObject;
import io.serverloader.util.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

/**
 * Файл процесса в папке сервера: по нему {@code status} понимает, жив ли сервер, а {@code stop}
 * находит, что останавливать. PID может переиспользоваться системой, поэтому проверяется ещё
 * и командная строка процесса — она должна упоминать jar этого сервера.
 */
public record RunningInfo(long pid, String profile, String jar, Instant startedAt, String command) {

    public static RunningInfo of(Process process, String profile, String jar, String command) {
        return new RunningInfo(process.pid(), profile, jar, Instant.now(), command);
    }

    public boolean isAlive() {
        return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    /** Жив ли процесс и действительно ли это наш сервер (защита от переиспользования PID). */
    public boolean matchesRunningServer(Path serverDir) {
        Optional<ProcessHandle> handle = ProcessHandle.of(pid);
        if (handle.isEmpty() || !handle.get().isAlive()) {
            return false;
        }
        String cmd = handle.get().info().commandLine().orElse("");
        if (cmd.isBlank()) {
            return true;
        }
        return cmd.contains(serverDir.toAbsolutePath().toString());
    }

    public void write(ServerLayout layout) {
        JsonObject json = new JsonObject();
        json.addProperty("pid", pid);
        json.addProperty("profile", profile);
        json.addProperty("jar", jar);
        json.addProperty("startedAt", startedAt == null ? null : startedAt.toString());
        json.addProperty("command", command);
        try {
            Json.write(layout.pidFile(), json);
        } catch (IOException e) {
            // статус — вспомогательная информация: если файл не записался, просто не будет status
        }
    }

    public static Optional<RunningInfo> read(ServerLayout layout) {
        Path file = layout.pidFile();
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            JsonObject json = Json.read(file);
            return Optional.of(new RunningInfo(
                    json.get("pid").getAsLong(),
                    Json.string(json, "profile"),
                    Json.string(json, "jar"),
                    parseInstant(Json.string(json, "startedAt")),
                    Json.string(json, "command")));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    public static void clear(ServerLayout layout) {
        try {
            Files.deleteIfExists(layout.pidFile());
        } catch (IOException ignored) {
            // мусорный файл перезапишется следующим запуском
        }
    }

    private static Instant parseInstant(String value) {
        try {
            return value == null ? null : Instant.parse(value);
        } catch (RuntimeException e) {
            return null;
        }
    }
}

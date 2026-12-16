package io.serverloader.run;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.server.RunningInfo;
import io.serverloader.server.ServerLayout;
import io.serverloader.server.ServerManifest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Управление уже запущенным сервером: {@code stop} шлёт SIGTERM (сервер Minecraft сохраняет мир
 * и выходит штатно), {@code status} смотрит pid-файл и проверяет, что процесс жив и это он.
 * RCON в milestone 1 не используется намеренно.
 */
public final class ProcessControl {

    private static final int STOP_TIMEOUT_SECONDS = 120;

    private ProcessControl() {
    }

    public enum StopResult {
        STOPPED,
        NOT_RUNNING,
        FORCED,
        FAILED
    }

    public static boolean isRunning(ServerLayout layout) {
        return info(layout).isPresent();
    }

    /** Сначала pid-файл утилиты, потом поиск процесса по командной строке (сервер принят через adopt). */
    public static Optional<RunningInfo> info(ServerLayout layout) {
        Optional<RunningInfo> recorded = RunningInfo.read(layout)
                .filter(running -> running.matchesRunningServer(layout.dir()));
        if (recorded.isPresent()) {
            return recorded;
        }
        return scanByCommandLine(layout);
    }

    private static Optional<RunningInfo> scanByCommandLine(ServerLayout layout) {
        Path dir = layout.dir().toAbsolutePath().normalize();
        String jar = launchJar(layout);
        if (jar == null) {
            return Optional.empty();
        }
        String marker = dir.resolve(jar).toString();
        long self = ProcessHandle.current().pid();
        return ProcessHandle.allProcesses()
                .filter(process -> process.pid() != self && process.isAlive())
                .filter(process -> process.info().commandLine()
                        .map(command -> command.contains(marker))
                        .orElse(false))
                .findFirst()
                .map(process -> new RunningInfo(process.pid(), null, jar, null,
                        process.info().commandLine().orElse("")));
    }

    private static String launchJar(ServerLayout layout) {
        if (Files.isRegularFile(layout.manifestFile())) {
            try {
                String jar = ServerManifest.read(layout.manifestFile()).jarFile();
                if (jar != null && !jar.contains("/") && !jar.contains("\\")) {
                    return jar;
                }
                return null;
            } catch (RuntimeException e) {
                return "server.jar";
            }
        }
        return "server.jar";
    }

    public static StopResult stop(ServerLayout layout) {
        Optional<RunningInfo> info = info(layout);
        if (info.isEmpty()) {
            RunningInfo.clear(layout);
            return StopResult.NOT_RUNNING;
        }
        long pid = info.get().pid();
        Optional<ProcessHandle> handle = ProcessHandle.of(pid);
        if (handle.isEmpty()) {
            RunningInfo.clear(layout);
            return StopResult.NOT_RUNNING;
        }
        ProcessHandle process = handle.get();
        boolean requested = process.destroy();
        if (!requested) {
            process.destroyForcibly();
            RunningInfo.clear(layout);
            return StopResult.FAILED;
        }
        try {
            process.onExit().get(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            RunningInfo.clear(layout);
            return StopResult.STOPPED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return StopResult.FAILED;
        } catch (java.util.concurrent.TimeoutException e) {
            process.destroyForcibly();
            try {
                process.onExit().get(15, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException ignored) {
                // процесс мог не умереть даже от SIGKILL: сообщим выше
            }
            RunningInfo.clear(layout);
            return StopResult.FORCED;
        } catch (java.util.concurrent.ExecutionException e) {
            throw new ServerLoaderException("Не удалось дождаться остановки сервера: " + e.getMessage(), e);
        }
    }
}

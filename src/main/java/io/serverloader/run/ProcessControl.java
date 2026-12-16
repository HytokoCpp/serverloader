package io.serverloader.run;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.server.RunningInfo;
import io.serverloader.server.ServerLayout;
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
        return RunningInfo.read(layout)
                .map(info -> info.matchesRunningServer(layout.dir()))
                .orElse(false);
    }

    public static Optional<RunningInfo> info(ServerLayout layout) {
        return RunningInfo.read(layout)
                .filter(running -> running.matchesRunningServer(layout.dir()));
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

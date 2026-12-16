package io.serverloader.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Запуск системных команд сервис-менеджера; в тестах подменяется, чтобы ничего не трогать. */
public interface CommandRunner {

    record Result(int exitCode, String output) {

        public boolean ok() {
            return exitCode == 0;
        }
    }

    Result run(List<String> command);

    /** Реальный запуск: без shell, с таймаутом и общим stdout/stderr. */
    final class Real implements CommandRunner {

        private static final int TIMEOUT_SECONDS = 60;

        @Override
        public Result run(List<String> command) {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            try {
                java.lang.Process process = builder.start();
                String output = new String(process.getInputStream().readAllBytes(),
                        StandardCharsets.UTF_8);
                if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    return new Result(124, output + "\nкоманда не ответила за "
                            + TIMEOUT_SECONDS + "s");
                }
                return new Result(process.exitValue(), output);
            } catch (IOException e) {
                return new Result(127, e.getMessage() == null ? e.toString() : e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new Result(130, "прервано");
            }
        }
    }
}

package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Запуск внешнего установщика (инсталлятор Forge, BuildTools) с тремя гарантиями:
 * вывод идёт потоком в консоль и в лог-файл, у процесса есть таймаут, а Ctrl-C завершает и дочерний
 * процесс, а не оставляет его сиротой.
 */
final class InstallProcess {

    private static final int TAIL_LINES = 30;

    private InstallProcess() {
    }

    record Output(int exitCode, boolean timedOut, List<String> tail, Path logFile) {

        boolean ok() {
            return exitCode == 0 && !timedOut;
        }

        String tailText() {
            return String.join(System.lineSeparator(), tail);
        }
    }

    static Output run(List<String> command, Path workingDir, Duration timeout, String what,
                      Path logFile, Consumer<String> echo) {
        try {
            Files.createDirectories(logFile.toAbsolutePath().getParent());
            Files.createDirectories(workingDir);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось подготовить папку для " + what + ": " + e.getMessage(), e);
        }
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workingDir.toFile());
        builder.redirectErrorStream(true);
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось запустить " + what + ": " + e.getMessage(), e);
        }

        Deque<String> tail = new ArrayDeque<>();
        Thread hook = new Thread(() -> {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }, "serverloader-install-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);

        Thread reader = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
                 BufferedWriter log = Files.newBufferedWriter(logFile, StandardCharsets.UTF_8)) {
                String line;
                while ((line = in.readLine()) != null) {
                    String clean = stripAnsi(line);
                    log.write(clean);
                    log.newLine();
                    synchronized (tail) {
                        tail.addLast(clean);
                        if (tail.size() > TAIL_LINES) {
                            tail.removeFirst();
                        }
                    }
                    if (echo != null) {
                        try {
                            echo.accept(clean);
                        } catch (RuntimeException ignored) {
                            // вывод не должен ронять установку
                        }
                    }
                }
            } catch (IOException ignored) {
                // процесс завершился или поток закрыт
            }
        }, "serverloader-install-output");
        reader.setDaemon(true);
        reader.start();

        boolean timedOut = false;
        int exitCode;
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                timedOut = true;
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
            reader.join(5_000);
            exitCode = process.isAlive() ? -1 : process.exitValue();
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new ServerLoaderException(what + " прерван", e);
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(hook);
            } catch (IllegalStateException ignored) {
                // JVM уже завершается
            }
        }
        List<String> tailCopy;
        synchronized (tail) {
            tailCopy = new ArrayList<>(tail);
        }
        return new Output(exitCode, timedOut, List.copyOf(tailCopy), logFile);
    }

    private static String stripAnsi(String line) {
        return line.replaceAll("\u001B\\[[;\\d]*[ -/]*[@-~]", "").replace("\u001B", "");
    }
}

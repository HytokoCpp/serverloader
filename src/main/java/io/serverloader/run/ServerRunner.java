package io.serverloader.run;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.javaenv.JavaRuntime;
import io.serverloader.server.Profile;
import io.serverloader.server.RunningInfo;
import io.serverloader.server.ServerLayout;
import io.serverloader.server.ServerManifest;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Запуск сервера в текущем терминале. Вывод сервера идёт в консоль как есть, stdin прокидывается
 * в сервер, а Ctrl-C (SIGINT) не убивает процесс грубо: shutdown-hook пишет в stdin команду
 * {@code stop}, ждёт штатного выхода и только потом выходит сам.
 */
public final class ServerRunner {

    private static final int GRACEFUL_TIMEOUT_SECONDS = 120;
    private static final int MAX_RESTART_ATTEMPTS = 10;

    private final JavaRuntime runtime;
    private final ServerLayout layout;
    private final ServerManifest manifest;
    private final Profile profile;
    private final String profileName;
    private final boolean detached;
    private final boolean addNoGui;

    public ServerRunner(JavaRuntime runtime, ServerLayout layout, ServerManifest manifest,
                        String profileName, Profile profile, boolean detached, boolean addNoGui) {
        this.runtime = runtime;
        this.layout = layout;
        this.manifest = manifest;
        this.profileName = profileName;
        this.profile = profile;
        this.detached = detached;
        this.addNoGui = addNoGui;
    }

    /** Полная командная строка запуска; вынесена для тестов и для печати «что запускаем». */
    public List<String> command() {
        List<String> command = new ArrayList<>();
        command.add(runtime.executable().toString());
        command.addAll(profile.jvmArgs());
        command.add("-Xms" + profile.memory().minHuman());
        command.add("-Xmx" + profile.memory().maxHuman());
        String launchFile = manifest.jarFile();
        if (LaunchFiles.isArgsFile(launchFile)) {
            command.add("@" + LaunchFiles.platformArgsFile(launchFile));
        } else {
            command.add("-jar");
            command.add(layout.jarFile(launchFile).toString());
        }
        command.addAll(profile.serverArgs());
        if (needsNoGui()) {
            command.add("nogui");
        }
        return command;
    }

    private boolean needsNoGui() {
        if (!addNoGui) {
            return false;
        }
        return profile.serverArgs().stream().noneMatch(arg -> arg.equalsIgnoreCase("nogui"));
    }

    public int run() {
        AtomicBoolean finished = new AtomicBoolean(false);
        AtomicBoolean stopping = new AtomicBoolean(false);
        Process[] current = new Process[1];

        Thread hook = new Thread(() -> {
            if (finished.get()) {
                return;
            }
            stopping.set(true);
            Process process = current[0];
            if (process == null || !process.isAlive()) {
                return;
            }
            System.out.println();
            System.out.println("Останавливаю сервер (stop)...");
            sendStop(process);
            boolean exited = waitFor(process, GRACEFUL_TIMEOUT_SECONDS);
            if (!exited) {
                System.out.println("Сервер не ответил на stop за " + GRACEFUL_TIMEOUT_SECONDS
                        + "s — завершаю принудительно");
                process.destroyForcibly();
            }
            Runtime.getRuntime().halt(0);
        }, "serverloader-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);

        int attempt = 0;
        int exitCode = 0;
        try {
            while (true) {
                Process process = start();
                current[0] = process;
                RunningInfo.of(process, profileName, manifest.jarFile(), String.join(" ", command()))
                        .write(layout);
                forwardStdin(process);
                exitCode = process.waitFor();
                RunningInfo.clear(layout);
                if (finished.get() || stopping.get()) {
                    break;
                }
                if (!profile.autoRestart() || exitCode == 0) {
                    break;
                }
                attempt++;
                if (attempt > MAX_RESTART_ATTEMPTS) {
                    System.out.println("Автоперезапуск остановлен: " + MAX_RESTART_ATTEMPTS + " попыток.");
                    break;
                }
                int delay = restartDelay(attempt);
                System.out.println("Сервер завершился с кодом " + exitCode
                        + ", перезапуск через " + delay + "s (попытка " + attempt + "/" + MAX_RESTART_ATTEMPTS + ")");
                if (!sleep(delay)) {
                    break;
                }
            }
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось запустить сервер: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            finished.set(true);
        }
        return exitCode;
    }

    /** Запуск в фоне: вывод в logs/latest.log, управление — через serverloader stop/status. */
    public long startDetached() {
        List<String> command = command();
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(layout.dir().toFile());
        builder.redirectErrorStream(true);
        try {
            java.nio.file.Files.createDirectories(layout.logsDir());
            builder.redirectOutput(ProcessBuilder.Redirect.appendTo(layout.latestLog().toFile()));
            Process process = builder.start();
            RunningInfo.of(process, profileName, manifest.jarFile(), String.join(" ", command)).write(layout);
            return process.pid();
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось запустить сервер в фоне: " + e.getMessage(), e);
        }
    }

    private Process start() throws IOException {
        List<String> command = command();
        System.out.println("$ " + String.join(" ", command));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(layout.dir().toFile());
        if (detached) {
            builder.redirectErrorStream(true);
            builder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        } else {
            builder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        }
        return builder.start();
    }

    private void forwardStdin(Process process) {
        if (detached) {
            return;
        }
        if (System.console() == null) {
            return;
        }
        try {
            BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            Thread thread = new Thread(() -> {
                try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(System.in))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        writer.write(line);
                        writer.newLine();
                        writer.flush();
                    }
                } catch (IOException ignored) {
                    // сервер уже закрыл stdin
                }
            }, "serverloader-stdin");
            thread.setDaemon(true);
            thread.start();
        } catch (RuntimeException ignored) {
            // без интерактивной консоли обходимся сигналами
        }
    }

    public static void sendStop(Process process) {
        try {
            var stdin = process.getOutputStream();
            stdin.write("stop\n".getBytes(StandardCharsets.UTF_8));
            stdin.flush();
        } catch (IOException ignored) {
            // stdin мог быть уже закрыт: тогда завершение пойдёт через destroy
        }
    }

    private static boolean waitFor(Process process, int seconds) {
        try {
            return process.waitFor(seconds, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private int restartDelay(int attempt) {
        long base = Math.max(1, profile.restartDelaySec());
        long delay = base * (1L << Math.min(attempt - 1, 6));
        return (int) Math.min(delay, 300);
    }

    private static boolean sleep(int seconds) {
        try {
            Thread.sleep(seconds * 1000L);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}

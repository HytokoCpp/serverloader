package io.serverloader.cli;

import io.serverloader.server.LogTailer;
import io.serverloader.server.ServerRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code logs}: последние строки latest.log и режим tail -f. */
@Command(name = "logs", description = "Показать logs/latest.log сервера")
public final class LogsCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера")
    private String server;

    @Option(names = "--lines", paramLabel = "<N>", defaultValue = "200",
            description = "Сколько последних строк показать (по умолчанию 200)")
    private int lines;

    @Option(names = "--follow", description = "Следить за файлом, как tail -f")
    private boolean follow;

    @Override
    public Integer call() {
        ServerRegistry.Entry entry = requireServer(server);
        if (lines <= 0) {
            throw new ServerLoaderException("--lines должен быть положительным");
        }
        Path log = entry.layout().latestLog();
        if (!Files.isRegularFile(log)) {
            if (!follow) {
                Console.line("Лога нет: " + log);
                Console.line("Сервер ещё не запускался? Запуск: serverloader run " + entry.name());
                return 0;
            }
            Console.info("Жду появления " + log + " ...");
            if (!waitForFile(log)) {
                return 0;
            }
        }
        printLast(log);
        if (!follow) {
            return 0;
        }
        LogTailer.Follower follower = new LogTailer.Follower(log);
        try {
            while (true) {
                List<String> newLines = follower.poll();
                for (String line : newLines) {
                    Console.line(line);
                }
                Thread.sleep(200);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось читать " + log + ": " + e.getMessage(), e);
        }
    }

    private void printLast(Path log) {
        try {
            for (String line : LogTailer.lastLines(log, lines)) {
                Console.line(line);
            }
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + log + ": " + e.getMessage(), e);
        }
    }

    private boolean waitForFile(Path log) {
        try {
            while (!Files.isRegularFile(log)) {
                Thread.sleep(500);
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}

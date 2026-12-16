package io.serverloader.cli;

import io.serverloader.run.ProcessControl;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code stop}: останавливает запущенный сервер по pid-файлу. */
@Command(name = "stop", description = "Остановить запущенный сервер")
public final class StopCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера или путь к его папке")
    private String name;

    @Override
    public Integer call() {
        var entry = requireServer(name);
        ProcessControl.StopResult result = ProcessControl.stop(entry.layout());
        switch (result) {
            case STOPPED -> {
                Console.ok("Сервер " + entry.name() + " остановлен");
                return 0;
            }
            case NOT_RUNNING -> {
                Console.info("Сервер " + entry.name() + " не запущен");
                return 0;
            }
            case FORCED -> {
                Console.warn("Сервер не остановился сам за отведённое время — процесс снят принудительно");
                return 1;
            }
            default -> {
                Console.problem("Не удалось остановить сервер " + entry.name());
                return 1;
            }
        }
    }
}

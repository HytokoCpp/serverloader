package io.serverloader.cli;

import io.serverloader.run.ProcessControl;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code status}: жив ли сервер, по какому профилю и с какого pid. */
@Command(name = "status", description = "Показать, запущен ли сервер")
public final class StatusCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера или путь к его папке")
    private String name;

    @Override
    public Integer call() {
        var entry = requireServer(name);
        var info = ProcessControl.info(entry.layout());
        if (info.isEmpty()) {
            Console.info("Сервер " + entry.name() + ": остановлен");
            return 0;
        }
        var running = info.get();
        Console.info("Сервер " + entry.name() + ": работает");
        Console.info("pid:      " + running.pid());
        Console.info("профиль:  " + (running.profile() == null ? "-" : running.profile()));
        Console.info("запущен:  " + io.serverloader.util.Text.timestamp(running.startedAt()) + " UTC");
        return 0;
    }
}

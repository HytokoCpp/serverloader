package io.serverloader.cli;

import io.serverloader.run.ProcessControl;
import io.serverloader.server.ServerRegistry;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/**
 * {@code restart}: останавливает сервер и поднимает его заново в фоне с выводом в logs/latest.log.
 * Фоновый режим нужен потому, что команда вызывается из уже занятого терминала.
 */
@Command(name = "restart", description = "Перезапустить сервер в фоне (лог в logs/latest.log)")
public final class RestartCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
    private String name;

    @Option(names = "--profile", paramLabel = "<profile>", description = "Профиль запуска")
    private String profileName;

    @Option(names = "--java", paramLabel = "<major|path>", description = "Переопределить Java")
    private String java;

    @Override
    public Integer call() {
        ServerRegistry.Entry entry = requireManagedServer(name);
        ServerLaunch launch = ServerLaunch.prepare(services(), entry, profileName, java);

        if (ProcessControl.isRunning(entry.layout())) {
            Console.info("Останавливаю текущий процесс...");
            ProcessControl.StopResult stop = ProcessControl.stop(entry.layout());
            if (stop == ProcessControl.StopResult.FAILED) {
                throw new ServerLoaderException("Не удалось остановить сервер " + name);
            }
        }

        ServerLaunch.Started started = launch.start();
        Console.ok("Сервер " + name + " запущен в фоне, pid " + started.pid());
        Console.info("лог: " + entry.layout().latestLog());
        Console.info("остановить: serverloader stop " + name);
        return 0;
    }
}

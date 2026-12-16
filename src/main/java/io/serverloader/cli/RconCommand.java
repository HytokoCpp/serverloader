package io.serverloader.cli;

import io.serverloader.server.RconService;
import io.serverloader.server.ServerRegistry;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code rcon}: включение, выключение и состояние RCON в server.properties. */
@Command(name = "rcon", description = "Настройки RCON сервера",
        subcommands = {RconCommand.Enable.class, RconCommand.Disable.class, RconCommand.Status.class})
public final class RconCommand extends BaseCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        CommandLine.usage(this, System.out);
        return 0;
    }

    @Command(name = "enable", description = "Включить RCON и задать случайный пароль")
    public static final class Enable extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера")
        private String server;

        @Option(names = "--port", paramLabel = "<N>", defaultValue = "25575",
                description = "Порт RCON (по умолчанию 25575)")
        private int port;

        @Option(names = "--stop", description = "Остановить запущенный сервер перед правкой")
        private boolean stop;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(server);
            RconService.Settings settings = RconService.enable(entry, port, stop);
            Console.line("");
            Console.ok("RCON включён для " + entry.name());
            Console.info("порт:    " + settings.port());
            Console.info("пароль:  " + settings.password());
            Console.info("файлы:   " + entry.layout().propertiesFile() + " и "
                    + entry.layout().manifestFile());
            Console.line("");
            Console.warn("Правка применится после запуска: serverloader restart " + entry.name()
                    + " (или run)");
            return 0;
        }
    }

    @Command(name = "disable", description = "Выключить RCON")
    public static final class Disable extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера")
        private String server;

        @Option(names = "--stop", description = "Остановить запущенный сервер перед правкой")
        private boolean stop;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(server);
            RconService.Settings settings = RconService.disable(entry, stop);
            Console.ok("RCON выключен для " + entry.name() + " (enable-rcon=false, порт "
                    + settings.port() + " и пароль сохранены)");
            Console.info("Применится после запуска: serverloader restart " + entry.name());
            return 0;
        }
    }

    @Command(name = "status", description = "Показать состояние RCON")
    public static final class Status extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера")
        private String server;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireServer(server);
            RconService.Settings settings = RconService.read(entry.layout(), entry.manifest());
            Console.line("Сервер " + entry.name() + ": RCON " + RconService.describe(settings));
            if (!settings.enabled()) {
                Console.line("Включить: serverloader rcon enable " + entry.name() + " --stop");
            } else {
                Console.info("порт:    " + settings.port());
                Console.info("пароль:  " + settings.password());
                Console.info("файлы:   " + entry.layout().propertiesFile() + " и server.json");
            }
            return 0;
        }
    }
}

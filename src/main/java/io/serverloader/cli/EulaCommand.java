package io.serverloader.cli;

import io.serverloader.server.Eula;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code eula}: отдельное явное согласие с Minecraft EULA. */
@Command(name = "eula", description = "Согласие с Minecraft EULA",
        subcommands = {EulaCommand.EulaAccept.class, EulaCommand.EulaStatus.class})
public final class EulaCommand implements Runnable {

    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    @Command(name = "accept", description = "Принять EULA для сервера (eula=true)")
    static final class EulaAccept extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
        String name;

        @Override
        public Integer call() {
            var entry = requireServer(name);
            Eula.accept(entry.layout());
            Console.ok("EULA принята для " + name + " (" + entry.layout().eulaFile() + ")");
            Console.line("Minecraft EULA: https://aka.ms/MinecraftEULA");
            return 0;
        }
    }

    @Command(name = "status", description = "Показать, принята ли EULA")
    static final class EulaStatus extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
        String name;

        @Override
        public Integer call() {
            var entry = requireServer(name);
            if (Eula.isAccepted(entry.layout().dir())) {
                Console.ok("EULA принята");
            } else {
                Console.warn("EULA не принята — сервер не запустится. serverloader eula accept " + name);
            }
            return 0;
        }
    }
}

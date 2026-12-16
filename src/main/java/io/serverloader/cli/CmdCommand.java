package io.serverloader.cli;

import io.serverloader.run.RconClient;
import io.serverloader.server.RconService;
import io.serverloader.server.ServerRegistry;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code cmd}: одна команда сервера через RCON. */
@Command(name = "cmd", description = "Отправить команду серверу через RCON")
public final class CmdCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера")
    private String server;

    @Parameters(index = "1..*", paramLabel = "<команда...>", description = "Команда без ведущего '/'")
    private String[] command;

    @Override
    public Integer call() {
        ServerRegistry.Entry entry = requireServer(server);
        String line = String.join(" ", command);
        if (line.startsWith("/")) {
            line = line.substring(1);
        }
        RconClient.Result result = RconService.command(entry, line);
        if (result.text().isBlank()) {
            Console.line("Команда выполнена; сервер не вернул текста.");
        } else {
            Console.line(result.text());
        }
        return 0;
    }
}

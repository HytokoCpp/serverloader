package io.serverloader.cli;

import io.serverloader.run.RconClient;
import io.serverloader.server.RconService;
import io.serverloader.server.ServerRegistry;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code players}: онлайн и список игроков через RCON list. */
@Command(name = "players", description = "Показать игроков онлайн через RCON")
public final class PlayersCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера")
    private String server;

    @Override
    public Integer call() {
        ServerRegistry.Entry entry = requireServer(server);
        RconClient.Players players = RconService.players(entry);
        if (players.online() < 0) {
            Console.warn("Не понял ответ RCON list: " + players.raw());
            return 0;
        }
        Console.line("Онлайн: " + players.online() + " из " + players.max());
        if (players.names().isEmpty()) {
            Console.info("Игроков нет");
        } else {
            Console.info("Игроки: " + String.join(", ", players.names()));
        }
        return 0;
    }
}

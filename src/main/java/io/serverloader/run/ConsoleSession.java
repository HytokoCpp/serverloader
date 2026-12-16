package io.serverloader.run;

import io.serverloader.cli.ServerLoaderException;
import java.util.List;

/**
 * Построчный диалог с сервером через RCON. Локальные команды начинаются с ':', серверные — как
 * есть; ошибка одной команды не закрывает сессию, Ctrl-C обрабатывает читатель строк.
 */
public final class ConsoleSession {

    public interface Remote {
        String command(String command);

        RconClient.Players players();
    }

    public interface Ui {
        String readLine(String prompt);

        void line(String message);

        void info(String message);

        void warn(String message);
    }

    private static final List<String> HELP = List.of(
            ":help      — эта справка",
            ":players   — кто онлайн (RCON list)",
            ":quit, :q  — выйти (сервер продолжает работать)",
            "Ctrl-C     — то же, что :quit",
            "Остальные строки отправляются серверу; ведущий '/' не нужен.");

    private final Remote remote;
    private final Ui ui;
    private final String prompt;

    public ConsoleSession(Remote remote, Ui ui, String prompt) {
        this.remote = remote;
        this.ui = ui;
        this.prompt = prompt;
    }

    public int run() {
        while (true) {
            String line;
            try {
                line = ui.readLine(prompt);
            } catch (RuntimeException e) {
                ui.warn("Ввод закрыт: " + e.getMessage());
                return 0;
            }
            if (line == null) {
                return 0;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.equals(":quit") || trimmed.equals(":q") || trimmed.equals(":exit")) {
                return 0;
            }
            if (trimmed.equals(":help") || trimmed.equals(":h")) {
                HELP.forEach(ui::line);
                continue;
            }
            if (trimmed.equals(":players") || trimmed.equals(":p")) {
                players();
                continue;
            }
            if (trimmed.startsWith(":")) {
                ui.warn("Неизвестная локальная команда '" + trimmed
                        + "'. Справка: :help");
                continue;
            }
            String command = trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
            try {
                String answer = remote.command(command);
                if (answer == null || answer.isBlank()) {
                    ui.line("Команда выполнена; сервер не вернул текста.");
                } else {
                    ui.line(answer);
                }
            } catch (ServerLoaderException e) {
                ui.warn(e.getMessage());
            }
        }
    }

    private void players() {
        try {
            RconClient.Players players = remote.players();
            if (players.online() < 0) {
                ui.warn("Не понял ответ RCON list: " + players.raw());
                return;
            }
            ui.line("Онлайн: " + players.online() + " из " + players.max());
            ui.info(players.names().isEmpty() ? "Игроков нет"
                    : "Игроки: " + String.join(", ", players.names()));
        } catch (ServerLoaderException e) {
            ui.warn(e.getMessage());
        }
    }
}

package io.serverloader.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ConsoleSessionTest {

    private static final class ScriptedUi implements ConsoleSession.Ui {

        private final List<String> input = new ArrayList<>();
        private final List<String> output = new ArrayList<>();
        private int index;

        private ScriptedUi(String... lines) {
            input.addAll(List.of(lines));
        }

        @Override
        public String readLine(String prompt) {
            return index >= input.size() ? null : input.get(index++);
        }

        @Override
        public void line(String message) {
            output.add(message);
        }

        @Override
        public void info(String message) {
            output.add("  " + message);
        }

        @Override
        public void warn(String message) {
            output.add("  [!] " + message);
        }
    }

    private static final class FakeRemote implements ConsoleSession.Remote {

        private final List<String> commands = new ArrayList<>();
        private String failOn;

        @Override
        public String command(String command) {
            commands.add(command);
            if (command.equals(failOn)) {
                throw new ServerLoaderException("RCON упал");
            }
            return "answer to " + command;
        }

        @Override
        public RconClient.Players players() {
            return new RconClient.Players(2, 20, List.of("Alice", "Bob"), "");
        }
    }

    @Test
    void forwardsCommandsAndExitsOnQuit() {
        ScriptedUi ui = new ScriptedUi("say hello", "/list", "", ":quit", "never");
        FakeRemote remote = new FakeRemote();

        int code = new ConsoleSession(remote, ui, "s> ").run();

        assertEquals(0, code);
        assertEquals(List.of("say hello", "list"), remote.commands);
        assertTrue(ui.output.contains("answer to say hello"));
        assertTrue(ui.output.contains("answer to list"));
    }

    @Test
    void localCommandsDoNotReachServer() {
        ScriptedUi ui = new ScriptedUi(":help", ":players", ":unknown", ":q");
        FakeRemote remote = new FakeRemote();

        new ConsoleSession(remote, ui, "s> ").run();

        assertTrue(remote.commands.isEmpty());
        assertTrue(ui.output.stream().anyMatch(line -> line.contains(":players")));
        assertTrue(ui.output.contains("Онлайн: 2 из 20"));
        assertTrue(ui.output.contains("  Игроки: Alice, Bob"));
        assertTrue(ui.output.stream().anyMatch(line -> line.contains("Неизвестная локальная")));
    }

    @Test
    void errorDoesNotCloseSession() {
        ScriptedUi ui = new ScriptedUi("bad", "good");
        FakeRemote remote = new FakeRemote();
        remote.failOn = "bad";

        new ConsoleSession(remote, ui, "s> ").run();

        assertTrue(ui.output.stream().anyMatch(line -> line.contains("RCON упал")));
        assertTrue(ui.output.contains("answer to good"));
    }

    @Test
    void eofExits() {
        ScriptedUi ui = new ScriptedUi();

        assertEquals(0, new ConsoleSession(new FakeRemote(), ui, "s> ").run());
    }
}

package io.serverloader.cli;

import io.serverloader.run.ConsoleSession;
import io.serverloader.run.RconClient;
import io.serverloader.server.RconService;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import org.jline.reader.EndOfFileException;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.UserInterruptException;
import org.jline.reader.impl.history.DefaultHistory;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code console}: построчный ввод команд в работающий сервер через RCON. */
@Command(name = "console", description = "Интерактивная консоль сервера через RCON")
public final class ConsoleCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера")
    private String server;

    @Option(names = "--profile", paramLabel = "<profile>",
            description = "Профиль (для справки; RCON от него не зависит)")
    private String profileName;

    @Override
    public Integer call() {
        ServerRegistry.Entry entry = requireManagedServer(server);
        ServerManifest manifest = entry.manifest();
        String profile = profileName == null ? manifest.defaultProfile() : profileName;
        manifest.profile(profileName);
        RconService.Settings settings = RconService.requireReady(entry);

        Console.line("Сервер " + entry.name() + ", профиль " + profile
                + ", RCON " + RconClient.HOST + ":" + settings.port());
        Console.info(":help, :players, :quit (Ctrl-C тоже выходит и не останавливает сервер)");
        Console.line("");

        ConsoleSession.Remote remote = new ConsoleSession.Remote() {
            @Override
            public String command(String command) {
                return RconService.command(entry, command).text();
            }

            @Override
            public RconClient.Players players() {
                return RconService.players(entry);
            }
        };
        String prompt = entry.name() + "> ";
        try {
            if (System.console() != null) {
                try (Terminal terminal = TerminalBuilder.builder().system(true).build()) {
                    LineReader reader = LineReaderBuilder.builder()
                            .terminal(terminal)
                            .history(new DefaultHistory())
                            .build();
                    return new ConsoleSession(remote, new JlineUi(reader), prompt).run();
                }
            }
            return new ConsoleSession(remote, new StreamUi(System.in, System.out), prompt).run();
        } catch (IOException e) {
            return new ConsoleSession(remote, new StreamUi(System.in, System.out), prompt).run();
        }
    }

    private static final class JlineUi implements ConsoleSession.Ui {

        private final LineReader reader;

        private JlineUi(LineReader reader) {
            this.reader = reader;
        }

        @Override
        public String readLine(String prompt) {
            try {
                return reader.readLine(prompt);
            } catch (UserInterruptException | EndOfFileException e) {
                return null;
            }
        }

        @Override
        public void line(String message) {
            System.out.println(message);
        }

        @Override
        public void info(String message) {
            System.out.println("  " + message);
        }

        @Override
        public void warn(String message) {
            System.out.println("  [!] " + message);
        }
    }

    private static final class StreamUi implements ConsoleSession.Ui {

        private final BufferedReader reader;
        private final PrintStream out;

        private StreamUi(java.io.InputStream in, PrintStream out) {
            this.reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            this.out = out;
        }

        @Override
        public String readLine(String prompt) {
            out.print(prompt);
            out.flush();
            try {
                return reader.readLine();
            } catch (IOException e) {
                return null;
            }
        }

        @Override
        public void line(String message) {
            out.println(message);
        }

        @Override
        public void info(String message) {
            out.println("  " + message);
        }

        @Override
        public void warn(String message) {
            out.println("  [!] " + message);
        }
    }
}

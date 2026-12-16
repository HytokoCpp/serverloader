package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * eula.txt пишется только с явным согласием: без --accept-eula создаётся eula=false,
 * и запуск отказывается стартовать с понятным сообщением, а не падением сервера.
 */
public final class Eula {

    private static final String HEADER = """
            # Согласие с Minecraft EULA (https://aka.ms/MinecraftEULA).
            # Утилита не принимает его за вас: serverloader eula accept <server> или create --accept-eula.
            """;

    private Eula() {
    }

    public static Path write(ServerLayout layout, boolean accepted) {
        return write(layout.dir(), accepted);
    }

    public static Path write(Path serverDir, boolean accepted) {
        Path file = serverDir.resolve(ServerLayout.EULA_FILE);
        String content = HEADER + "eula=" + (accepted ? "true" : "false") + System.lineSeparator();
        try {
            if (Files.isRegularFile(file) && accepted && isAccepted(serverDir)) {
                return file;
            }
            io.serverloader.util.AtomicFiles.writeString(file, content);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать eula.txt: " + e.getMessage(), e);
        }
        return file;
    }

    public static boolean isAccepted(Path serverDir) {
        Path file = serverDir.resolve(ServerLayout.EULA_FILE);
        if (!Files.isRegularFile(file)) {
            return false;
        }
        try {
            for (String line : Files.readAllLines(file)) {
                String trimmed = line.trim();
                if (trimmed.startsWith("#") || trimmed.isEmpty()) {
                    continue;
                }
                int equals = trimmed.indexOf('=');
                if (equals > 0 && trimmed.substring(0, equals).trim().equalsIgnoreCase("eula")) {
                    return "true".equalsIgnoreCase(trimmed.substring(equals + 1).trim());
                }
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    public static void requireAccepted(ServerLayout layout) {
        if (!isAccepted(layout.dir())) {
            throw new ServerLoaderException("Сервер " + layout.name() + " не может стартовать: EULA не принята.\n"
                    + "Примите её командой: serverloader eula accept " + layout.name()
                    + "\nФайл: " + layout.eulaFile());
        }
    }

    public static void accept(ServerLayout layout) {
        write(layout, true);
    }

    public static List<String> lines(Path serverDir) {
        Path file = serverDir.resolve(ServerLayout.EULA_FILE);
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            return Files.readAllLines(file).stream()
                    .filter(line -> !line.isBlank() && !line.trim().startsWith("#"))
                    .map(line -> line.toLowerCase(Locale.ROOT))
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }
}

package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * server.properties с разумными значениями по умолчанию. Файл создаётся только если его нет:
 * правки пользователя (и порт из профиля при первом запуске) не перезаписываются ни при update,
 * ни при смене профиля.
 */
public final class ServerProperties {

    private ServerProperties() {
    }

    public static String defaults(String motd, int port) {
        return """
                # Сгенерировано ServerLoader; правьте файл свободно — update его не трогает.
                server-port=%d
                motd=%s
                level-name=world
                gamemode=survival
                difficulty=easy
                max-players=20
                online-mode=true
                view-distance=10
                simulation-distance=10
                enable-command-block=false
                spawn-protection=16
                """.formatted(port, motd == null || motd.isBlank() ? "ServerLoader server" : motd);
    }

    public static boolean exists(ServerLayout layout) {
        return Files.isRegularFile(layout.propertiesFile());
    }

    /** TODO milestone 2: чтение порта при смене профиля. */
    public static int port(ServerLayout layout) {
        return portOrDefault(layout, 25565);
    }

    public static int portOrDefault(ServerLayout layout, int fallback) {
        Path file = layout.propertiesFile();
        if (!Files.isRegularFile(file)) {
            return fallback;
        }
        try {
            for (String line : Files.readAllLines(file)) {
                String trimmed = line.trim();
                if (trimmed.startsWith("#") || trimmed.isEmpty()) {
                    continue;
                }
                int equals = trimmed.indexOf('=');
                if (equals > 0 && trimmed.substring(0, equals).trim().equals("server-port")) {
                    return Integer.parseInt(trimmed.substring(equals + 1).trim());
                }
            }
        } catch (IOException | NumberFormatException e) {
            return fallback;
        }
        return fallback;
    }

    public static void createIfMissing(ServerLayout layout, int port, String motd) {
        if (exists(layout)) {
            return;
        }
        try {
            io.serverloader.util.AtomicFiles.writeString(layout.propertiesFile(), defaults(motd, port));
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать server.properties: " + e.getMessage(), e);
        }
    }
}

package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.AtomicFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    /** Все ключи в порядке файла; комментарии и пустые строки пропускаются. */
    public static Map<String, String> entries(Path file) {
        Map<String, String> entries = new LinkedHashMap<>();
        if (!Files.isRegularFile(file)) {
            return entries;
        }
        try {
            for (String line : Files.readAllLines(file)) {
                String trimmed = line.trim();
                if (trimmed.startsWith("#") || trimmed.isEmpty()) {
                    continue;
                }
                int equals = trimmed.indexOf('=');
                if (equals > 0) {
                    entries.put(trimmed.substring(0, equals).trim(),
                            trimmed.substring(equals + 1).trim());
                }
            }
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + file + ": " + e.getMessage(), e);
        }
        return entries;
    }

    /** Значение ключа или null; комментарии и порядок строк не важны. */
    public static String value(Path file, String key) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            for (String line : Files.readAllLines(file)) {
                String trimmed = line.trim();
                if (trimmed.startsWith("#") || trimmed.isEmpty()) {
                    continue;
                }
                int equals = trimmed.indexOf('=');
                if (equals > 0 && trimmed.substring(0, equals).trim().equals(key)) {
                    return trimmed.substring(equals + 1).trim();
                }
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    /**
     * Меняет только перечисленные ключи, сохраняя комментарии, порядок и остальные записи.
     * Новые ключи добавляются в конце файла.
     */
    public static void update(ServerLayout layout, Map<String, String> values) {
        Path file = layout.propertiesFile();
        List<String> lines = new ArrayList<>();
        if (Files.isRegularFile(file)) {
            try {
                lines.addAll(Files.readAllLines(file));
            } catch (IOException e) {
                throw new ServerLoaderException("Не удалось прочитать " + file + ": " + e.getMessage(), e);
            }
        }
        Set<String> missing = new LinkedHashSet<>(values.keySet());
        List<String> result = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#") || trimmed.isEmpty()) {
                result.add(line);
                continue;
            }
            int equals = trimmed.indexOf('=');
            if (equals <= 0) {
                result.add(line);
                continue;
            }
            String key = trimmed.substring(0, equals).trim();
            if (values.containsKey(key)) {
                result.add(key + "=" + values.get(key));
                missing.remove(key);
            } else {
                result.add(line);
            }
        }
        for (String key : missing) {
            result.add(key + "=" + values.get(key));
        }
        try {
            AtomicFiles.writeString(file, String.join(System.lineSeparator(), result)
                    + System.lineSeparator());
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + file + ": " + e.getMessage(), e);
        }
    }

    /** Удаляет только перечисленные ключи, сохраняя комментарии, пустые строки и порядок. */
    public static void remove(ServerLayout layout, Set<String> keys) {
        Path file = layout.propertiesFile();
        if (!Files.isRegularFile(file)) {
            return;
        }
        List<String> result = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(file)) {
                String trimmed = line.trim();
                int equals = trimmed.indexOf('=');
                if (!trimmed.startsWith("#") && !trimmed.isEmpty() && equals > 0
                        && keys.contains(trimmed.substring(0, equals).trim())) {
                    continue;
                }
                result.add(line);
            }
            AtomicFiles.writeString(file, String.join(System.lineSeparator(), result)
                    + (result.isEmpty() ? "" : System.lineSeparator()));
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + file + ": " + e.getMessage(), e);
        }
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

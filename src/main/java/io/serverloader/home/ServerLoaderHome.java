package io.serverloader.home;

import io.serverloader.cli.ServerLoaderException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Дом утилиты: {@code $SERVERLOADER_HOME} или {@code ~/.serverloader}.
 * Внутри лежат javas/ (установленные JDK), servers/ (серверы по умолчанию), cache/ (скачанные файлы)
 * и config.json. Все пути — Path, чтобы одинаково работать на macOS, Linux и Windows.
 */
public record ServerLoaderHome(Path root) {

    public static final String ENV_VARIABLE = "SERVERLOADER_HOME";

    public ServerLoaderHome {
        if (root == null) {
            throw new IllegalArgumentException("Дом утилиты не задан");
        }
        root = root.toAbsolutePath().normalize();
    }

    public static ServerLoaderHome resolve() {
        String fromEnv = System.getenv(ENV_VARIABLE);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return new ServerLoaderHome(Path.of(fromEnv));
        }
        return new ServerLoaderHome(Path.of(System.getProperty("user.home")).resolve(".serverloader"));
    }

    public static ServerLoaderHome at(Path root) {
        return new ServerLoaderHome(root);
    }

    public Path javasDir() {
        return root.resolve("javas");
    }

    public Path serversDir() {
        return root.resolve("servers");
    }

    public Path cacheDir() {
        return root.resolve("cache");
    }

    public Path configFile() {
        return root.resolve("config.json");
    }

    public Path serverDir(String name) {
        return serversDir().resolve(name);
    }

    /** Создаёт скелет дома; возвращает список того, что реально появилось. */
    public void ensureLayout() {
        try {
            Files.createDirectories(root);
            Files.createDirectories(serversDir());
            Files.createDirectories(javasDir());
            Files.createDirectories(cacheDir());
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось создать дом " + root + ": " + e.getMessage(), e);
        }
        ensureWritable(root);
    }

    public Config config() {
        return Config.load(configFile());
    }

    public void saveConfig(Config config) {
        ensureLayout();
        config.save(configFile());
    }

    private static void ensureWritable(Path dir) {
        try {
            Path probe = Files.createTempFile(dir, ".write-test", ".tmp");
            Files.deleteIfExists(probe);
        } catch (IOException e) {
            throw new ServerLoaderException("Папка " + dir + " недоступна для записи: " + e.getMessage(), e);
        }
    }

    /** Диагностика для doctor: есть ли дом, какие папки существуют, можно ли писать. */
    public boolean isWritable() {
        try {
            Files.createDirectories(root);
            Path probe = Files.createTempFile(root, ".write-test", ".tmp");
            Files.deleteIfExists(probe);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public long freeSpace() {
        try {
            return Files.getFileStore(root).getUsableSpace();
        } catch (IOException e) {
            return -1;
        }
    }

    static void touch(Path file) {
        try {
            Files.writeString(file, "", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось создать " + file + ": " + e.getMessage(), e);
        }
    }
}

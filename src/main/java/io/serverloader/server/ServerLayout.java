package io.serverloader.server;

import java.nio.file.Path;

/** Раскладка папки одного сервера: всё, что утилита там создаёт, названо в одном месте. */
public record ServerLayout(Path dir) {

    public static final String EULA_FILE = "eula.txt";
    public static final String PROPERTIES_FILE = "server.properties";
    public static final String PID_FILE = ".serverloader-process.json";
    public static final String LOGS_DIR = "logs";

    public ServerLayout {
        dir = dir.toAbsolutePath().normalize();
    }

    public static ServerLayout of(Path dir) {
        return new ServerLayout(dir);
    }

    public String name() {
        return dir.getFileName().toString();
    }

    public Path manifestFile() {
        return dir.resolve(ServerManifest.FILE_NAME);
    }

    public Path jarFile(String jarName) {
        return dir.resolve(jarName);
    }

    public Path eulaFile() {
        return dir.resolve(EULA_FILE);
    }

    public Path propertiesFile() {
        return dir.resolve(PROPERTIES_FILE);
    }

    public Path pidFile() {
        return dir.resolve(PID_FILE);
    }

    public Path logsDir() {
        return dir.resolve(LOGS_DIR);
    }

    public Path latestLog() {
        return logsDir().resolve("latest.log");
    }

    public ServerManifest manifest() {
        return ServerManifest.read(manifestFile());
    }

    public boolean isManaged() {
        return ServerManifest.exists(manifestFile());
    }
}

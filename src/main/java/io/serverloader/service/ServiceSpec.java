package io.serverloader.service;

import java.nio.file.Path;

/** Всё, что нужно для генерации юнита: абсолютные пути, профиль, Java и параметры перезапуска. */
public record ServiceSpec(String serverName, String profile, Path home, Path serverDir,
                          Path appHome, Path javaPath, Path userHome, boolean restart,
                          int restartDelaySec, boolean system) {

    public ServiceSpec {
        home = home.toAbsolutePath().normalize();
        serverDir = serverDir.toAbsolutePath().normalize();
        appHome = appHome.toAbsolutePath().normalize();
        javaPath = javaPath.toAbsolutePath().normalize();
        userHome = userHome.toAbsolutePath().normalize();
        if (restartDelaySec <= 0) {
            restartDelaySec = 10;
        }
    }

    public Path logFile() {
        return serverDir.resolve("logs").resolve("service.log");
    }

    public String launcher() {
        return appHome.resolve("bin").resolve("serverloader").toString();
    }

    public String windowsLauncher() {
        return appHome.resolve("bin").resolve("serverloader.bat").toString();
    }

    public String safeName() {
        String safe = serverName.replaceAll("[^A-Za-z0-9_.-]", "_");
        return safe.isBlank() ? "server" : safe;
    }
}

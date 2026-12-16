package io.serverloader.service;

import io.serverloader.cli.ServerLoaderException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Генерация юнитов и лаунчеров; чистые функции, поэтому все три ОС проверяются тестами на любой. */
public final class ServiceUnits {

    public static final String SYSTEMD_PREFIX = "serverloader-";
    public static final String LAUNCHD_PREFIX = "io.serverloader.";
    public static final String WINDOWS_TASK_PREFIX = "ServerLoader\\";
    public static final String WINDOWS_LAUNCHER = ".serverloader-service.cmd";

    private ServiceUnits() {
    }

    public static ServiceUnit forPlatform(ServicePlatform platform, ServiceSpec spec) {
        return switch (platform) {
            case LINUX -> systemd(spec);
            case MACOS -> launchd(spec);
            case WINDOWS -> windows(spec);
            case UNSUPPORTED -> throw new ServerLoaderException(
                    "Автозапуск не поддерживается на этой системе.\n"
                            + "Поддерживаются Linux (systemd), macOS (launchd) и Windows (schtasks).");
        };
    }

    public static String systemdUnitName(ServiceSpec spec) {
        return SYSTEMD_PREFIX + spec.safeName() + ".service";
    }

    public static Path systemdPath(ServiceSpec spec) {
        Path dir = spec.system()
                ? Path.of("/etc/systemd/system")
                : spec.userHome().resolve(".config").resolve("systemd").resolve("user");
        return dir.resolve(systemdUnitName(spec));
    }

    static ServiceUnit systemd(ServiceSpec spec) {
        Path path = systemdPath(spec);
        String wantedBy = spec.system() ? "multi-user.target" : "default.target";
        String restart = spec.restart() ? "on-failure" : "no";
        String content = """
                [Unit]
                Description=ServerLoader: %s
                After=network-online.target
                Wants=network-online.target

                [Service]
                Type=simple
                WorkingDirectory=%s
                Environment=%s
                ExecStart=%s run %s --profile %s --java %s
                Restart=%s
                RestartSec=%d
                TimeoutStopSec=180

                [Install]
                WantedBy=%s
                """.formatted(
                oneLine(spec.serverName()),
                quote(spec.serverDir().toString()),
                quote("SERVERLOADER_HOME=" + spec.home()),
                quote(spec.launcher()),
                quote(spec.serverName()),
                quote(spec.profile()),
                quote(spec.javaPath().toString()),
                restart,
                spec.restartDelaySec(),
                wantedBy);
        return ServiceUnit.file(path, content, systemdUnitName(spec));
    }

    public static String launchdLabel(ServiceSpec spec) {
        return LAUNCHD_PREFIX + spec.safeName();
    }

    public static Path launchdPath(ServiceSpec spec) {
        return spec.userHome().resolve("Library").resolve("LaunchAgents")
                .resolve(launchdLabel(spec) + ".plist");
    }

    static ServiceUnit launchd(ServiceSpec spec) {
        String label = launchdLabel(spec);
        String keepAlive = spec.restart()
                ? "    <key>KeepAlive</key>\n"
                        + "    <dict>\n"
                        + "        <key>SuccessfulExit</key>\n"
                        + "        <false/>\n"
                        + "    </dict>"
                : "    <key>KeepAlive</key>\n    <false/>";
        String content = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0">
                <dict>
                    <key>Label</key>
                    <string>%s</string>
                    <key>ProgramArguments</key>
                    <array>
                        <string>%s</string>
                        <string>run</string>
                        <string>%s</string>
                        <string>--profile</string>
                        <string>%s</string>
                        <string>--java</string>
                        <string>%s</string>
                    </array>
                    <key>EnvironmentVariables</key>
                    <dict>
                        <key>SERVERLOADER_HOME</key>
                        <string>%s</string>
                    </dict>
                    <key>WorkingDirectory</key>
                    <string>%s</string>
                    <key>RunAtLoad</key>
                    <true/>
                %s
                    <key>ThrottleInterval</key>
                    <integer>%d</integer>
                    <key>ProcessType</key>
                    <string>Background</string>
                    <key>StandardOutPath</key>
                    <string>%s</string>
                    <key>StandardErrorPath</key>
                    <string>%s</string>
                </dict>
                </plist>
                """.formatted(
                xml(label),
                xml(spec.launcher()),
                xml(spec.serverName()),
                xml(spec.profile()),
                xml(spec.javaPath().toString()),
                xml(spec.home().toString()),
                xml(spec.serverDir().toString()),
                keepAlive,
                spec.restartDelaySec(),
                xml(spec.logFile().toString()),
                xml(spec.logFile().toString()));
        return ServiceUnit.file(launchdPath(spec), content, label);
    }

    public static String windowsTaskName(ServiceSpec spec) {
        return WINDOWS_TASK_PREFIX + oneLine(spec.serverName());
    }

    public static Path windowsLauncherPath(ServiceSpec spec) {
        return spec.serverDir().resolve(WINDOWS_LAUNCHER);
    }

    static ServiceUnit windows(ServiceSpec spec) {
        Path path = windowsLauncherPath(spec);
        String content = windowsLauncherContent(spec);
        return new ServiceUnit(path, content, windowsTaskName(spec), null, null,
                windowsTaskName(spec));
    }

    static String windowsLauncherContent(ServiceSpec spec) {
        String log = bat(spec.logFile().toString());
        StringBuilder content = new StringBuilder();
        content.append("@echo off\r\n");
        content.append("rem Generated by ServerLoader for ").append(oneLine(spec.serverName()))
                .append("; remove: serverloader service uninstall ")
                .append(oneLine(spec.serverName())).append("\r\n");
        content.append("setlocal\r\n");
        content.append("set \"SERVERLOADER_HOME=").append(bat(spec.home().toString()))
                .append("\"\r\n");
        content.append("cd /d \"").append(bat(spec.serverDir().toString())).append("\"\r\n");
        if (spec.restart()) {
            content.append("set /a SERVERLOADER_TRIES=0\r\n");
            content.append(":serverloader_run\r\n");
        }
        content.append("call \"").append(bat(spec.windowsLauncher()))
                .append("\" run \"").append(bat(spec.serverName()))
                .append("\" --profile \"").append(bat(spec.profile()))
                .append("\" --java \"").append(bat(spec.javaPath().toString()))
                .append("\" >> \"").append(log).append("\" 2>&1\r\n");
        content.append("if %ERRORLEVEL% EQU 0 exit /b 0\r\n");
        if (spec.restart()) {
            content.append("set /a SERVERLOADER_TRIES+=1\r\n");
            content.append("if %SERVERLOADER_TRIES% GEQ 10 exit /b %ERRORLEVEL%\r\n");
            content.append("timeout /t ").append(spec.restartDelaySec())
                    .append(" /nobreak >nul\r\n");
            content.append("goto serverloader_run\r\n");
        } else {
            content.append("exit /b %ERRORLEVEL%\r\n");
        }
        return content.toString();
    }

    /** systemd понимает кавычки и свои спецификаторы: % удваиваем, кавычки и слеши экранируем. */
    static String quote(String value) {
        String escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("%", "%%").replace("\n", " ").replace("\r", " ");
        return "\"" + escaped + "\"";
    }

    static String xml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    static String bat(String value) {
        return value.replace("%", "%%");
    }

    private static String oneLine(String value) {
        return value == null ? "" : value.replace("\n", " ").replace("\r", " ");
    }

    /** Ищет корень распакованного дистрибутива по пути класса (lib/*.jar → ../bin). */
    public static Path appHome() {
        try {
            var source = ServiceUnits.class.getProtectionDomain().getCodeSource();
            if (source == null) {
                return null;
            }
            Path location = Path.of(source.getLocation().toURI()).toAbsolutePath().normalize();
            if (!Files.isRegularFile(location)) {
                return null;
            }
            Path lib = location.getParent();
            Path home = lib == null ? null : lib.getParent();
            if (home == null || lib.getFileName() == null || !"lib".equals(lib.getFileName().toString())) {
                return null;
            }
            return home;
        } catch (Exception e) {
            return null;
        }
    }
}

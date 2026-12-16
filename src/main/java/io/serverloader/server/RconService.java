package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.run.ProcessControl;
import io.serverloader.run.RconClient;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Настройка RCON в {@code server.properties} без перезаписи остальных ключей/комментариев и
 * хранение пароля/порта в {@code server.json}. Сам RCON-клиент описан в {@link RconClient}.
 */
public final class RconService {

    public static final int DEFAULT_PORT = 25575;
    private static final String ALPHABET =
            "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    public record Settings(boolean enabled, int port, String password) {
    }

    private RconService() {
    }

    public static Settings read(ServerLayout layout, ServerManifest manifest) {
        String enabled = ServerProperties.value(layout.propertiesFile(), "enable-rcon");
        String port = ServerProperties.value(layout.propertiesFile(), "rcon.port");
        String password = ServerProperties.value(layout.propertiesFile(), "rcon.password");
        ServerManifest.Rcon stored = manifest == null ? null : manifest.rcon();
        boolean on = enabled == null
                ? stored != null && Boolean.TRUE.equals(stored.enabled())
                : "true".equalsIgnoreCase(enabled.trim());
        int resolvedPort = parseInt(port, stored == null || stored.port() == null
                ? DEFAULT_PORT : stored.port());
        String resolvedPassword = password == null || password.isBlank()
                ? stored == null ? "" : stored.password() : password;
        if (resolvedPassword == null) {
            resolvedPassword = "";
        }
        return new Settings(on, resolvedPort, resolvedPassword);
    }

    public static Settings enable(ServerRegistry.Entry entry, int port, boolean allowStop) {
        UpdateService.requireStopped(entry, allowStop);
        validatePort(port);
        requireFreePort(port);
        ServerProperties.createIfMissing(entry.layout(), 25565, entry.name());
        String password = randomPassword();
        Map<String, String> values = new LinkedHashMap<>();
        values.put("enable-rcon", "true");
        values.put("rcon.port", Integer.toString(port));
        values.put("rcon.password", password);
        ServerProperties.update(entry.layout(), values);
        ServerManifest manifest = ServerManifest.read(entry.layout().manifestFile());
        manifest.withRcon(new ServerManifest.Rcon(password, port, true))
                .write(entry.layout().manifestFile());
        return new Settings(true, port, password);
    }

    public static Settings disable(ServerRegistry.Entry entry, boolean allowStop) {
        UpdateService.requireStopped(entry, allowStop);
        ServerManifest manifest = ServerManifest.read(entry.layout().manifestFile());
        Settings current = read(entry.layout(), manifest);
        ServerProperties.update(entry.layout(), Map.of("enable-rcon", "false"));
        manifest.withRcon(new ServerManifest.Rcon(current.password(), current.port(), false))
                .write(entry.layout().manifestFile());
        return new Settings(false, current.port(), current.password());
    }

    /** Проверка «сервер запущен и RCON настроен», общая для {@code cmd}, {@code players} и консоли. */
    public static Settings requireReady(ServerRegistry.Entry entry) {
        ServerManifest manifest = ServerManifest.exists(entry.layout().manifestFile())
                ? ServerManifest.read(entry.layout().manifestFile()) : null;
        Settings settings = read(entry.layout(), manifest);
        requireRunning(entry);
        if (!settings.enabled()) {
            throw new ServerLoaderException("RCON у сервера " + entry.name() + " выключен."
                    + "\nВключить: serverloader rcon enable " + entry.name()
                    + " --stop (после правки нужен запуск/перезапуск сервера)");
        }
        if (settings.password() == null || settings.password().isBlank()) {
            throw new ServerLoaderException("В server.properties пустой rcon.password —"
                    + " включите RCON заново: serverloader rcon enable " + entry.name() + " --stop");
        }
        return settings;
    }

    public static RconClient.Result command(ServerRegistry.Entry entry, String command) {
        Settings settings = requireReady(entry);
        return RconClient.execute(settings.port(), settings.password(), command);
    }

    public static RconClient.Players players(ServerRegistry.Entry entry) {
        return RconClient.parseList(command(entry, "list").text());
    }

    public static void requireRunning(ServerRegistry.Entry entry) {
        if (!ProcessControl.isRunning(entry.layout())) {
            throw new ServerLoaderException("Сервер " + entry.name() + " не запущен."
                    + "\nЗапустить: serverloader run " + entry.name());
        }
    }

    public static String randomPassword() {
        StringBuilder password = new StringBuilder(16);
        for (int i = 0; i < 16; i++) {
            password.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return password.toString();
    }

    private static void validatePort(int port) {
        if (port < 1 || port > 65535) {
            throw new ServerLoaderException("Порт RCON должен быть 1-65535, получено: " + port);
        }
    }

    private static void requireFreePort(int port) {
        try (ServerSocket probe = new ServerSocket()) {
            probe.setReuseAddress(false);
            probe.bind(new InetSocketAddress("127.0.0.1", port));
        } catch (IOException e) {
            throw new ServerLoaderException("Порт " + port + " уже занят: " + e.getMessage()
                    + "\nВыберите другой: serverloader rcon enable <сервер> --port <N>", e);
        }
    }

    private static int parseInt(String value, int fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static String describe(Settings settings) {
        return settings.enabled()
                ? "включён, порт " + settings.port() + ", пароль " + settings.password()
                : "выключен";
    }
}

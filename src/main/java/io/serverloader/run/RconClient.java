package io.serverloader.run;

import io.serverloader.cli.ServerLoaderException;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Свой клиент RCON без внешних зависимостей: логин (3), команда (2), ответ (0). Ответ Minecraft
 * может прийти несколькими пакетами; читаем первый с обычным таймаутом, затем коротко добираем
 * остальные. Ошибки переводим в понятные сообщения для CLI.
 */
public final class RconClient {

    public static final String HOST = "127.0.0.1";
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);
    private static final int DRAIN_TIMEOUT_MILLIS = 300;

    public record Result(String command, String text, List<RconPacket> packets) {
    }

    private RconClient() {
    }

    public static Result execute(int port, String password, String command) {
        return execute(port, password, command, DEFAULT_TIMEOUT);
    }

    public static Result execute(int port, String password, String command, Duration timeout) {
        int loginId = ThreadLocalRandom.current().nextInt(1, 1_000_000);
        int commandId = loginId + 1;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(HOST, port), 3_000);
            socket.setSoTimeout((int) timeout.toMillis());
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();

            new RconPacket(loginId, RconPacket.LOGIN, password).write(out);
            RconPacket auth = RconPacket.read(in);
            if (auth.requestId() == -1 || auth.requestId() != loginId) {
                throw new ServerLoaderException("Неверный пароль RCON. Проверьте rcon.password"
                        + " в server.properties (или включите заново: serverloader rcon enable <сервер>).");
            }

            new RconPacket(commandId, RconPacket.COMMAND, command).write(out);
            List<RconPacket> packets = new ArrayList<>();
            boolean first = true;
            while (true) {
                try {
                    RconPacket packet = RconPacket.read(in);
                    if (packet.requestId() == commandId && packet.type() == RconPacket.RESPONSE) {
                        packets.add(packet);
                        if (packet.body().isEmpty()) {
                            break;
                        }
                    }
                    if (first) {
                        socket.setSoTimeout(DRAIN_TIMEOUT_MILLIS);
                        first = false;
                    }
                } catch (SocketTimeoutException e) {
                    if (first) {
                        throw new ServerLoaderException("RCON не ответил на команду за "
                                + timeout.toSeconds() + "s. Сервер мог не принять пароль или порт занят.");
                    }
                    break;
                } catch (EOFException e) {
                    if (packets.isEmpty()) {
                        throw new ServerLoaderException("RCON закрыл соединение без ответа");
                    }
                    break;
                }
            }
            String text = RconPacket.join(packets, commandId);
            return new Result(command, text, packets);
        } catch (ConnectException e) {
            throw new ServerLoaderException("Не удалось подключиться к RCON на " + HOST + ":" + port
                    + ".\nСервер не запущен, RCON выключен или порт другой."
                    + "\nПроверить: serverloader rcon status <сервер>");
        } catch (SocketTimeoutException e) {
            throw new ServerLoaderException("RCON на " + HOST + ":" + port + " не ответил за "
                    + timeout.toSeconds() + "s. Порт занят другим процессом или сервер завис.");
        } catch (IOException e) {
            throw new ServerLoaderException("Ошибка RCON-соединения: " + e.getMessage(), e);
        }
    }

    /** Minecraft отвечает на list строкой вида «There are 0 of a max of 20 players online: ...». */
    public record Players(int online, int max, List<String> names, String raw) {
    }

    public static Players parseList(String text) {
        if (text == null) {
            return new Players(-1, -1, List.of(), "");
        }
        var matcher = java.util.regex.Pattern.compile(
                "There are (\\d+) of a max of (\\d+) players online:?\\s*(.*)",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(text.trim());
        if (!matcher.find()) {
            return new Players(-1, -1, List.of(), text);
        }
        List<String> names = new ArrayList<>();
        for (String name : matcher.group(3).split(",")) {
            if (!name.isBlank()) {
                names.add(name.trim());
            }
        }
        return new Players(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                names, text.trim());
    }

    public static String printable(String text) {
        return new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}

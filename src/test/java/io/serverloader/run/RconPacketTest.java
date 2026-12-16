package io.serverloader.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class RconPacketTest {

    @Test
    void encodesLittleEndianLengthWithNullTerminator() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new RconPacket(7, RconPacket.COMMAND, "hello").write(out);

        byte[] bytes = out.toByteArray();
        assertEquals(10 + 5 + 4, bytes.length, "длина поля + id + type + тело + 2 NUL");
        assertEquals(15, java.nio.ByteBuffer.wrap(bytes, 0, 4)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt());

        RconPacket decoded = RconPacket.read(new ByteArrayInputStream(bytes));
        assertEquals(7, decoded.requestId());
        assertEquals(RconPacket.COMMAND, decoded.type());
        assertEquals("hello", decoded.body());
    }

    @Test
    void rejectsBrokenLength() {
        byte[] broken = new byte[]{5, 0, 0, 0, 1, 0, 0, 0};
        assertThrows(Exception.class,
                () -> RconPacket.read(new ByteArrayInputStream(broken)));
    }

    @Test
    void joinsMultiPacketResponseInOrder() {
        List<RconPacket> packets = List.of(
                new RconPacket(2, RconPacket.RESPONSE, "one "),
                new RconPacket(3, RconPacket.RESPONSE, "другой запрос"),
                new RconPacket(2, RconPacket.RESPONSE, "two"));

        assertEquals("one two", RconPacket.join(packets, 2));
    }

    @Test
    void realClientReadsSplitResponseFromLocalServer() throws Exception {
        ServerSocket server = new ServerSocket(0);
        try {
            int port = server.getLocalPort();
            Thread fake = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    InputStream in = socket.getInputStream();
                    OutputStream out = socket.getOutputStream();
                    RconPacket login = RconPacket.read(in);
                    new RconPacket(login.requestId(), RconPacket.RESPONSE, "").write(out);
                    RconPacket command = RconPacket.read(in);
                    new RconPacket(command.requestId(), RconPacket.RESPONSE, "There are 0 ")
                            .write(out);
                    new RconPacket(command.requestId(), RconPacket.RESPONSE, "of a max of 20")
                            .write(out);
                    Thread.sleep(100);
                } catch (Exception ignored) {
                    // клиент уже получил ответ и закрыл сокет
                }
            }, "fake-rcon");
            fake.start();

            RconClient.Result result = RconClient.execute(port, "secret", "list");
            assertEquals("There are 0 of a max of 20", result.text());
            assertEquals(2, result.packets().size());

            server.close();
            fake.join(2_000);
        } finally {
            server.close();
        }
    }

    @Test
    void wrongPasswordIsAClearError() throws Exception {
        ServerSocket server = new ServerSocket(0);
        try {
            Thread fake = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    InputStream in = socket.getInputStream();
                    RconPacket login = RconPacket.read(in);
                    new RconPacket(-1, RconPacket.RESPONSE, "").write(socket.getOutputStream());
                } catch (Exception ignored) {
                    // тест проверяет только сообщение клиента
                }
            }, "fake-rcon-auth");
            fake.start();

            ServerLoaderException error = assertThrows(ServerLoaderException.class,
                    () -> RconClient.execute(server.getLocalPort(), "wrong", "list"));
            assertTrue(error.getMessage().contains("Неверный пароль"));

            server.close();
            fake.join(2_000);
        } finally {
            server.close();
        }
    }

    @Test
    void parsesListResponse() {
        RconClient.Players empty = RconClient.parseList("There are 0 of a max of 20 players online: ");
        assertEquals(0, empty.online());
        assertEquals(20, empty.max());
        assertTrue(empty.names().isEmpty());

        RconClient.Players two = RconClient.parseList(
                "There are 2 of a max of 20 players online: Alice, Bob");
        assertEquals(2, two.online());
        assertEquals(List.of("Alice", "Bob"), two.names());

        RconClient.Players unchanged = RconClient.parseList("unknown output");
        assertEquals(-1, unchanged.online());
        assertEquals("unknown output", unchanged.raw());
    }
}

package io.serverloader.run;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Пакет RCON: little-endian длина (без первых четырёх байт), id запроса, тип и тело с двумя
 * завершающими NUL. Длина всегда 10 + размер тела, поэтому чтение не зависит от внешних библиотек.
 */
public record RconPacket(int requestId, int type, String body) {

    public static final int LOGIN = 3;
    public static final int COMMAND = 2;
    public static final int RESPONSE = 0;
    private static final int MAX_BODY = 1024 * 1024;

    public RconPacket {
        body = body == null ? "" : body;
    }

    public void write(OutputStream out) throws IOException {
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buffer = ByteBuffer.allocate(12 + bodyBytes.length + 2)
                .order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(bodyBytes.length + 10);
        buffer.putInt(requestId);
        buffer.putInt(type);
        buffer.put(bodyBytes);
        buffer.put((byte) 0);
        buffer.put((byte) 0);
        out.write(buffer.array());
        out.flush();
    }

    public static RconPacket read(InputStream in) throws IOException {
        int length = readInt(in);
        if (length < 10 || length > MAX_BODY) {
            throw new IOException("Некорректная длина RCON-пакета: " + length);
        }
        int requestId = readInt(in);
        int type = readInt(in);
        byte[] body = in.readNBytes(length - 8);
        if (body.length != length - 8) {
            throw new java.io.EOFException("RCON-пакет оборвался: ожидалось " + (length - 8)
                    + " байт тела, получено " + body.length);
        }
        int firstNull = 0;
        while (firstNull < body.length && body[firstNull] != 0) {
            firstNull++;
        }
        return new RconPacket(requestId, type,
                new String(body, 0, firstNull, StandardCharsets.UTF_8));
    }

    /** Ответ RCON может прийти несколькими пакетами; тело склеивается в порядке прихода. */
    public static String join(List<RconPacket> packets, int requestId) {
        StringBuilder text = new StringBuilder();
        for (RconPacket packet : packets) {
            if (packet.requestId() == requestId && packet.type() == RESPONSE) {
                text.append(packet.body());
            }
        }
        return text.toString();
    }

    private static int readInt(InputStream in) throws IOException {
        byte[] bytes = in.readNBytes(4);
        if (bytes.length != 4) {
            throw new java.io.EOFException("RCON-пакет оборвался на заголовке");
        }
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }
}

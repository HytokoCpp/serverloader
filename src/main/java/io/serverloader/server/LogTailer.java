package io.serverloader.server;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Чтение последних строк latest.log и «tail -f» по растущему файлу без внешних утилит. */
public final class LogTailer {

    private LogTailer() {
    }

    public static List<String> lastLines(Path file, int lines) throws IOException {
        if (!Files.isRegularFile(file) || lines <= 0) {
            return List.of();
        }
        Deque<String> tail = new ArrayDeque<>();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                tail.addLast(line);
                if (tail.size() > lines) {
                    tail.removeFirst();
                }
            }
        }
        return new ArrayList<>(tail);
    }

    /** Позиция ставится на конец файла; {@link #poll()} отдаёт только новые завершённые строки. */
    public static final class Follower {

        private final Path file;
        private long position;
        private byte[] pending = new byte[0];

        public Follower(Path file) {
            this.file = file;
            try {
                this.position = Files.isRegularFile(file) ? Files.size(file) : 0;
            } catch (IOException e) {
                this.position = 0;
            }
        }

        public List<String> poll() throws IOException {
            if (!Files.isRegularFile(file)) {
                return List.of();
            }
            long size = Files.size(file);
            if (size < position) {
                position = 0;
                pending = new byte[0];
            }
            if (size == position) {
                return List.of();
            }
            byte[] chunk = new byte[(int) Math.min(size - position, Integer.MAX_VALUE)];
            try (RandomAccessFile reader = new RandomAccessFile(file.toFile(), "r")) {
                reader.seek(position);
                reader.readFully(chunk);
            }
            position += chunk.length;
            pending = concat(pending, chunk);
            int lastNewline = lastNewline(pending);
            if (lastNewline < 0) {
                return List.of();
            }
            byte[] complete = java.util.Arrays.copyOf(pending, lastNewline);
            pending = java.util.Arrays.copyOfRange(pending, lastNewline + 1, pending.length);
            List<String> lines = new ArrayList<>();
            int start = 0;
            for (int i = 0; i <= complete.length; i++) {
                if (i == complete.length || complete[i] == '\n') {
                    String line = new String(complete, start, i - start, StandardCharsets.UTF_8);
                    lines.add(line.endsWith("\r") ? line.substring(0, line.length() - 1) : line);
                    start = i + 1;
                }
            }
            return lines;
        }

        public Path file() {
            return file;
        }

        private static byte[] concat(byte[] first, byte[] second) {
            if (first.length == 0) {
                return second;
            }
            byte[] joined = new byte[first.length + second.length];
            System.arraycopy(first, 0, joined, 0, first.length);
            System.arraycopy(second, 0, joined, first.length, second.length);
            return joined;
        }

        private static int lastNewline(byte[] bytes) {
            for (int i = bytes.length - 1; i >= 0; i--) {
                if (bytes[i] == '\n') {
                    return i;
                }
            }
            return -1;
        }
    }
}

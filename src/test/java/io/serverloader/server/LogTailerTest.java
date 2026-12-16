package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogTailerTest {

    @Test
    void returnsLastLines(@TempDir Path temp) throws IOException {
        Path log = temp.resolve("latest.log");
        Files.writeString(log, "one\ntwo\nthree\nfour\n");

        assertEquals(List.of("three", "four"), LogTailer.lastLines(log, 2));
        assertEquals(List.of("one", "two", "three", "four"), LogTailer.lastLines(log, 100));
        assertEquals(List.of(), LogTailer.lastLines(log, 0));
    }

    @Test
    void missingFileHasNoLines(@TempDir Path temp) throws IOException {
        Path log = temp.resolve("nope.log");

        assertEquals(List.of(), LogTailer.lastLines(log, 10));
        assertEquals(List.of(), new LogTailer.Follower(log).poll());
    }

    @Test
    void followerOnlySeesLinesAppendedAfterItStarts(@TempDir Path temp) throws IOException {
        Path log = temp.resolve("latest.log");
        Files.writeString(log, "old-one\nold-two\n");

        LogTailer.Follower follower = new LogTailer.Follower(log);
        assertEquals(List.of(), follower.poll());

        Files.writeString(log, "new\n", java.nio.file.StandardOpenOption.APPEND);
        assertEquals(List.of("new"), follower.poll());
        assertEquals(List.of(), follower.poll());
    }

    @Test
    void followerWaitsForCompleteLineAndStripsCarriageReturn(@TempDir Path temp) throws IOException {
        Path log = temp.resolve("latest.log");
        Files.writeString(log, "");
        LogTailer.Follower follower = new LogTailer.Follower(log);

        Files.writeString(log, "[12:00:00] [Server thread/INFO]: partial",
                java.nio.file.StandardOpenOption.APPEND);
        assertEquals(List.of(), follower.poll());

        Files.writeString(log, " line\r\nnext\r\n", java.nio.file.StandardOpenOption.APPEND);
        assertEquals(List.of("[12:00:00] [Server thread/INFO]: partial line", "next"),
                follower.poll());
    }

    @Test
    void followerRestartsAfterTruncation(@TempDir Path temp) throws IOException {
        Path log = temp.resolve("latest.log");
        Files.writeString(log, "long-line-one\nlong-line-two\n");
        LogTailer.Follower follower = new LogTailer.Follower(log);

        Files.writeString(log, "fresh\n");
        assertEquals(List.of("fresh"), follower.poll());
    }

    @Test
    void followerWorksAcrossUtf8Split() throws IOException {
        Path log = Files.createTempFile("sl-log", ".log");
        try {
            LogTailer.Follower follower = new LogTailer.Follower(log);
            byte[] line = "[Server] привет\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            Files.write(log, java.util.Arrays.copyOf(line, line.length - 2),
                    java.nio.file.StandardOpenOption.APPEND);
            assertEquals(List.of(), follower.poll());

            Files.write(log, java.util.Arrays.copyOfRange(line, line.length - 2, line.length),
                    java.nio.file.StandardOpenOption.APPEND);
            assertEquals(List.of("[Server] привет"), follower.poll());
        } finally {
            Files.deleteIfExists(log);
        }
    }

    @Test
    void followerKeepsReadingGrowingFile(@TempDir Path temp) throws IOException {
        Path log = temp.resolve("latest.log");
        Files.writeString(log, "");
        LogTailer.Follower follower = new LogTailer.Follower(log);
        for (int i = 0; i < 5; i++) {
            Files.writeString(log, "line-" + i + "\n", java.nio.file.StandardOpenOption.APPEND);
            assertEquals(List.of("line-" + i), follower.poll());
        }
        assertTrue(Files.size(log) > 0);
    }
}

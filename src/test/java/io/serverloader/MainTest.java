package io.serverloader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.Console;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MainTest {

    private final PrintStream originalOut = System.out;
    private final PrintStream originalErr = System.err;
    private ByteArrayOutputStream out;
    private ByteArrayOutputStream err;

    @BeforeEach
    void capture() {
        Console.setColor(false);
        out = new ByteArrayOutputStream();
        err = new ByteArrayOutputStream();
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    @AfterEach
    void restore() {
        System.setOut(originalOut);
        System.setErr(originalErr);
        Console.setColor(Console.autoColor());
    }

    @Test
    void withoutArgumentsPrintsTheSameUsageAsTheCli() {
        int code = Main.run(new String[0]);

        assertEquals(0, code);
        String text = out.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("Usage: serverloader"));
        assertTrue(text.contains("Commands:"));
        assertTrue(text.contains("props"));
        assertFalse(text.contains("не подключены"));
    }

    @Test
    void versionIsPrintedWithoutAStubBanner() {
        int code = Main.run(new String[]{"--version"});

        assertEquals(0, code);
        String text = out.toString(StandardCharsets.UTF_8);
        assertTrue(text.startsWith("serverloader "));
        assertTrue(text.contains(Version.display()));
        assertFalse(text.contains("не подключены"));
    }

    @Test
    void unknownCommandExitsWithTwo() {
        int code = Main.run(new String[]{"no-such-command"});

        assertEquals(2, code);
        assertFalse(err.toString(StandardCharsets.UTF_8).isBlank());
    }

    @Test
    void noPlaceholderEntryPointTextRemainsInTheRepository() throws IOException {
        try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
            for (Path source : sources.filter(file -> file.toString().endsWith(".java")).toList()) {
                assertFalse(Files.readString(source).contains("не подключены"), source.toString());
            }
        }
    }
}

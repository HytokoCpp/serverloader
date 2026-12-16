package io.serverloader.cli;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ConsoleColorTest {

    private final PrintStream originalOut = System.out;
    private final PrintStream originalErr = System.err;

    @AfterEach
    void restore() {
        System.setOut(originalOut);
        System.setErr(originalErr);
        Console.setColor(Console.autoColor());
    }

    @Test
    void colorCanBeTurnedOffForPipesAndTests() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));

        Console.setColor(true);
        Console.ok("готово");
        Console.warn("осторожно");
        Console.problem("сломано");
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("\u001b[32m[ok]\u001b[0m"));

        out.reset();
        Console.setColor(false);
        Console.ok("готово");
        Console.warn("осторожно");
        Console.problem("сломано");
        String plain = out.toString(StandardCharsets.UTF_8);
        assertFalse(plain.contains("\u001b["));
        assertTrue(plain.contains("[ok] готово"));
    }

    @Test
    void errorsGoToStderrWithColor() {
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));

        Console.setColor(true);
        Console.error("нет сервера");

        String output = err.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("Ошибка: "));
        assertTrue(output.contains("\u001b[31m"));
    }
}

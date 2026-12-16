package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuildToolsInstallerTest {

    static String fixture(String name) throws IOException {
        try (InputStream in = BuildToolsInstallerTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void javaRangeComesFromSpigotVersionMetadata() throws IOException {
        int[] modern = BuildToolsInstaller.parseJavaRange(fixture("spigot-versions-26.4.json"), 25);
        int[] older = BuildToolsInstaller.parseJavaRange(fixture("spigot-versions-1.20.6.json"), 21);
        int[] mixed = BuildToolsInstaller.parseJavaRange(fixture("spigot-versions-1.21.11.json"), 21);

        assertEquals(25, modern[0]);
        assertEquals(27, modern[1]);
        assertEquals(21, older[0]);
        assertEquals(22, older[1]);
        assertEquals(21, mixed[0]);
        assertEquals(26, mixed[1], "1.21.11 пускает Java 21-26");
    }

    @Test
    void brokenOrMissingRangeFallsBackToCoreRequirement() {
        assertNull(BuildToolsInstaller.parseJavaRange("не json", 25));
        assertNull(BuildToolsInstaller.parseJavaRange("{\"name\":\"1\"}", 25));
        assertEquals(8, BuildToolsInstaller.classMajorToJava(52));
        assertEquals(21, BuildToolsInstaller.classMajorToJava(65));
        assertEquals(25, BuildToolsInstaller.classMajorToJava(69));
    }

    @Test
    void javaMismatchGetsAHintToInstallRightJava() {
        String tail = "*** The version you have requested to build requires Java versions"
                + " between [Java 21, Java 22], but you are using Java 25";

        String hint = BuildToolsInstaller.hint(tail);

        assertTrue(hint.contains("java install"));
        assertTrue(hint.contains("21"));
    }

    @Test
    void gitProblemGetsAHint() {
        assertTrue(BuildToolsInstaller.hint("fatal: git not found").toLowerCase().contains("git"));
        assertEquals("", BuildToolsInstaller.hint("Что-то совсем другое"));
    }

    @Test
    void findsBuiltJarByCoreAndVersion(@TempDir Path out) throws IOException {
        Files.writeString(out.resolve("spigot-1.20.6.jar"), "x");
        Files.writeString(out.resolve("craftbukkit-1.20.6.jar"), "y");

        assertEquals(out.resolve("craftbukkit-1.20.6.jar"),
                BuildToolsInstaller.findBuilt(out, "craftbukkit", "1.20.6"));
        assertEquals(out.resolve("spigot-1.20.6.jar"), BuildToolsInstaller.findBuilt(out, "spigot", "1.20.6"));
        assertNull(BuildToolsInstaller.findBuilt(out, "craftbukkit", "26.4"));
        assertNull(BuildToolsInstaller.findBuilt(out.resolve("nope"), "spigot", "1.20.6"));
    }

    @Test
    void echoKeepsBuildMilestonesAndDropsMavenNoise() throws IOException {
        String body = fixture("buildtools-1.20.6-lines.txt");
        String captured = capture(() -> body.lines().forEach(BuildToolsInstaller::echo));

        assertTrue(captured.contains("Compiling Bukkit"), captured);
        assertTrue(captured.contains("Compiling CraftBukkit"), captured);
        assertTrue(captured.contains("Success! Everything completed successfully"), captured);
        assertTrue(captured.contains("BuildTools version"), captured);
        assertTrue(!captured.contains("Progress ("), "progress-бар не должен попадать в консоль");
        assertTrue(!captured.contains("Downloaded from"), "строки maven-загрузок не нужны");
        assertTrue(!captured.contains("[INFO]"), "служебные строки maven не нужны");
        assertTrue(!captured.contains("Patching "), "патчи считаются десятками строк");
    }

    private static String capture(Runnable action) {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
            action.run();
        } finally {
            System.setOut(original);
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }
}

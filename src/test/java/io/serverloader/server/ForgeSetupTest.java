package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ForgeSetupTest {

    @Test
    void prefersShimJarOverOtherRootJars(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("forge-26.4-67.0.6-installer.jar"), "installer");
        Files.writeString(dir.resolve("forge-26.4-67.0.6.jar"), "plain");
        Files.writeString(dir.resolve("forge-26.4-67.0.6-shim.jar"), "shim");

        assertEquals("forge-26.4-67.0.6-shim.jar", ForgeSetup.detectLaunch(dir));
    }

    @Test
    void findsOldForgeLauncherJarInRoot(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("forge-1.16.5-36.2.42-installer.jar"), "installer");
        Files.writeString(dir.resolve("forge-1.16.5-36.2.42.jar"), "launcher");

        assertEquals("forge-1.16.5-36.2.42.jar", ForgeSetup.detectLaunch(dir));
    }

    @Test
    void neoforgeUsesArgsFileFromLibraries(@TempDir Path dir) throws IOException {
        Path args = dir.resolve("libraries/net/neoforged/neoforge/26.4.0.34-beta/unix_args.txt");
        Files.createDirectories(args.getParent());
        Files.writeString(args, "-classpath ...");

        assertEquals("libraries/net/neoforged/neoforge/26.4.0.34-beta/unix_args.txt", ForgeSetup.detectLaunch(dir));
    }

    @Test
    void nothingToLaunchIsNull(@TempDir Path dir) {
        assertNull(ForgeSetup.detectLaunch(dir));
    }

    @Test
    void echoKeepsInstallerMilestonesAndDropsLibraryNoise() {
        StringBuilder printed = new StringBuilder();
        java.io.PrintStream original = System.out;
        try {
            System.setOut(new java.io.PrintStream(new java.io.OutputStream() {
                @Override
                public void write(int b) {
                    printed.append((char) b);
                }
            }, true));
            ForgeSetup.echo("Considering library org.ow2.asm:asm:9.11");
            ForgeSetup.echo("  Downloading library from https://maven.neoforged.net/x.jar");
            ForgeSetup.echo("The server installed successfully");
            ForgeSetup.echo("Extracting main jar:");
        } finally {
            System.setOut(original);
        }
        String text = printed.toString();
        assertEquals(true, text.contains("The server installed successfully"), text);
        assertEquals(true, text.contains("Extracting main jar:"), text);
        assertEquals(false, text.contains("Considering library"), text);
        assertEquals(false, text.contains("Downloading library from"), text);
    }
}

package io.serverloader.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.javaenv.JavaRuntime;
import io.serverloader.server.Memory;
import io.serverloader.server.Profile;
import io.serverloader.server.ServerLayout;
import io.serverloader.server.ServerManifest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerRunnerTest {

    private JavaRuntime fakeJava(Path dir) throws IOException {
        Path home = dir.resolve("jdk");
        Files.createDirectories(home.resolve("bin"));
        Files.createFile(JavaRuntime.javaExecutable(home));
        Files.writeString(home.resolve("release"), "JAVA_VERSION=\"25.0.2\"\n");
        return JavaRuntime.of(home);
    }

    private ServerManifest manifest(String coreId) {
        return ServerManifest.create("test", coreId, "1.21.11", "133", "server.jar",
                "sha256", "a".repeat(64), Profile.ofMemory(new Memory(1024, 2048)));
    }

    @Test
    void buildsCommandLineInSpecifiedOrder(@TempDir Path dir) throws IOException {
        Profile profile = new Profile("auto", new Memory(1024, 2048),
                List.of("-XX:+UseG1GC"), List.of("-Dfoo=bar"), null, false, 10);
        ServerRunner runner = new ServerRunner(fakeJava(dir), ServerLayout.of(dir),
                manifest("paper"), "default", profile, false, true);

        List<String> command = runner.command();

        String java = JavaRuntime.javaExecutable(dir.resolve("jdk")).toString();
        assertEquals(List.of(java, "-XX:+UseG1GC", "-Xms1G", "-Xmx2G", "-jar",
                dir.resolve("server.jar").toString(), "-Dfoo=bar", "nogui"), command);
    }

    @Test
    void proxyCoreDoesNotGetNoGuiArgument(@TempDir Path dir) throws IOException {
        ServerRunner runner = new ServerRunner(fakeJava(dir), ServerLayout.of(dir),
                manifest("velocity"), "default", Profile.ofMemory(Memory.DEFAULT), false, false);

        List<String> command = runner.command();

        assertFalse(command.contains("nogui"));
        assertTrue(command.contains("-jar"));
        assertTrue(command.get(command.indexOf("-jar") + 1).endsWith("server.jar"));
    }

    @Test
    void explicitNoguiInArgsIsNotDuplicated(@TempDir Path dir) throws IOException {
        Profile profile = Profile.ofMemory(Memory.DEFAULT).withServerArgs(List.of("nogui", "--forceUpgrade"));
        ServerRunner runner = new ServerRunner(fakeJava(dir), ServerLayout.of(dir),
                manifest("paper"), "default", profile, false, true);

        List<String> command = runner.command();

        assertEquals(1, command.stream().filter("nogui"::equals).count());
        assertEquals("--forceUpgrade", command.getLast());
    }

    @Test
    void argsFileLaunchUsesAtPrefixInsteadOfJar(@TempDir Path dir) throws IOException {
        String args = "libraries/net/neoforged/neoforge/26.4.0.34-beta/unix_args.txt";
        ServerManifest manifest = ServerManifest.create("neo1", "neoforge", "26.4", "26.4.0.34-beta",
                args, "sha1", "c".repeat(40), Profile.ofMemory(Memory.DEFAULT));
        ServerRunner runner = new ServerRunner(fakeJava(dir), ServerLayout.of(dir), manifest,
                "default", Profile.ofMemory(new Memory(1024, 2048)), false, true);

        List<String> command = runner.command();

        assertFalse(command.contains("-jar"));
        assertTrue(command.contains("@" + LaunchFiles.platformArgsFile(args)),
                "Forge/NeoForge запускаются через @файл аргументов: " + command);
        assertEquals("nogui", command.getLast());
    }

    @Test
    void platformArgsFileSwitchesToWinArgsOnlyOnWindows() {
        String unix = "libraries/net/minecraftforge/forge/26.4-67.0.6/unix_args.txt";
        String win = "libraries/net/minecraftforge/forge/26.4-67.0.6/win_args.txt";
        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");

        assertEquals(windows ? win : unix, LaunchFiles.platformArgsFile(unix));
        assertEquals(win, LaunchFiles.platformArgsFile(win), "win_args.txt остаётся собой на любой ОС");
    }

    @Test
    void usesJarNameFromManifest(@TempDir Path dir) throws IOException {
        ServerManifest manifest = ServerManifest.create("fabric1", "fabric", "1.21.11", "0.20.1",
                "fabric-server-launch.jar", "sha1", "b".repeat(40),
                Profile.ofMemory(Memory.DEFAULT));
        ServerRunner runner = new ServerRunner(fakeJava(dir), ServerLayout.of(dir), manifest,
                "default", Profile.ofMemory(Memory.DEFAULT), false, true);

        assertTrue(runner.command().stream().anyMatch(arg -> arg.endsWith("fabric-server-launch.jar")));
    }
}

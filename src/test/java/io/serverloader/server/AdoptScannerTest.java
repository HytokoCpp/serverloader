package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.meta.CoreCatalog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AdoptScannerTest {

    private final CoreCatalog catalog = CoreCatalog.loadDefault();

    @Test
    void recognizesPaperclipJar(@TempDir Path dir) throws IOException {
        TestJars.paperclip(dir.resolve("server.jar"), "paper", "26.4");

        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);

        assertEquals("paper", detection.coreId());
        assertEquals("26.4", detection.version());
        assertEquals("server.jar", detection.launchFile());
        assertTrue(detection.findings().stream().anyMatch(line -> line.contains("versions.list")),
                "сканер должен показать, из чего взял бренд: " + detection.findings());
    }

    @Test
    void recognizesSpigotMarkerInVersionsList(@TempDir Path dir) throws IOException {
        TestJars.write(dir.resolve("server.jar"), java.util.Map.of(
                "META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\r\nMain-Class: org.bukkit.craftbukkit.bootstrap.Main\r\n\r\n",
                "META-INF/versions.list",
                "99615a87ba66\t*spigot-26.4-R0.1-SNAPSHOT.jar\n"));

        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);

        assertEquals("spigot", detection.coreId());
        assertEquals("26.4", detection.version());
    }

    @Test
    void recognizesForgeByLibrariesAndArgsFile(@TempDir Path dir) throws IOException {
        Path forge = dir.resolve("libraries/net/minecraftforge/forge/26.4-67.0.6");
        Files.createDirectories(forge);
        Files.writeString(forge.resolve("unix_args.txt"), "--module-path libs\n");
        TestJars.withManifest(dir.resolve("forge-26.4-67.0.6-shim.jar"),
                "net.minecraftforge.bootstrap.shim.Main");

        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);

        assertEquals("forge", detection.coreId());
        assertEquals("26.4", detection.version());
        assertEquals("67.0.6", detection.build());
        assertEquals("libraries/net/minecraftforge/forge/26.4-67.0.6/unix_args.txt",
                detection.launchFile());
    }

    @Test
    void recognizesNeoForgeWithoutRootJar(@TempDir Path dir) throws IOException {
        Path neoforge = dir.resolve("libraries/net/neoforged/neoforge/26.4.0.34-beta");
        Files.createDirectories(neoforge);
        Files.writeString(neoforge.resolve("win_args.txt"), "--module-path libs;\n");

        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);

        assertEquals("neoforge", detection.coreId());
        assertEquals("26.4", detection.version());
        assertEquals("26.4.0.34-beta", detection.build());
        assertEquals("libraries/net/neoforged/neoforge/26.4.0.34-beta/win_args.txt",
                detection.launchFile());
    }

    @Test
    void recognizesFabricByLaunchJarAndLoader(@TempDir Path dir) throws IOException {
        TestJars.withManifest(dir.resolve("fabric-server-launch.jar"),
                "net.fabricmc.loader.impl.launch.server.FabricServerLauncher");
        TestJars.vanilla(dir.resolve("server.jar"), "26.4");
        Files.createDirectories(dir.resolve("libraries/net/fabricmc/fabric-loader/0.19.2"));

        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);

        assertEquals("fabric", detection.coreId());
        assertEquals("26.4", detection.version());
        assertEquals("0.19.2", detection.build());
        assertEquals("fabric-server-launch.jar", detection.launchFile());
    }

    @Test
    void legacyFabricIsFoundByItsLibraries(@TempDir Path dir) throws IOException {
        TestJars.withManifest(dir.resolve("fabric-server-launch.jar"),
                "net.fabricmc.loader.impl.launch.server.FabricServerLauncher");
        Files.writeString(dir.resolve("server.jar"), "not a real jar");
        Files.createDirectories(dir.resolve("libraries/net/fabricmc/fabric-loader/0.20.1"));
        Files.createDirectories(dir.resolve("libraries/net/legacyfabric/intermediary/1.13.2"));

        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);

        assertEquals("legacyfabric", detection.coreId());
        assertEquals("1.13.2", detection.version());
        assertEquals("fabric-server-launch.jar", detection.launchFile());
    }

    @Test
    void arclightWithFabricLibrariesIsNotMistakenForFabric(@TempDir Path dir) throws IOException {
        Files.createDirectories(dir.resolve("libraries/net/fabricmc/fabric-loader/0.20.1"));
        TestJars.write(dir.resolve("server.jar"), java.util.Map.of(
                "META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\r\n"
                        + "Main-Class: io.izzel.arclight.server.Launcher\r\n"
                        + "Implementation-Title: Arclight\r\n"
                        + "Implementation-Version: arclight-26.1.2-1.1.0-SNAPSHOT-9e3febe\r\n\r\n"));

        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);

        assertEquals("arclight", detection.coreId());
        assertEquals("26.1.2", detection.version());
        assertEquals("server.jar", detection.launchFile());
    }

    @Test
    void spongeTitleUsesOnlyItsOwnManifestSection(@TempDir Path dir) throws IOException {
        TestJars.write(dir.resolve("server.jar"), java.util.Map.of(
                "META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\r\n"
                        + "Main-Class: org.spongepowered.vanilla.installer.InstallerMain\r\n"
                        + "Implementation-Title: SpongeVanilla\r\n"
                        + "Implementation-Version: 26.4-22.0.0-RC2974\r\n\r\n"
                        + "Name: org/objectweb/asm/\r\nImplementation-Version: 9.10.1\r\n\r\n"));

        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);

        assertEquals("spongevanilla", detection.coreId());
        assertEquals("26.4", detection.version());
    }

    @Test
    void emptyFolderAsksForFlags(@TempDir Path dir) {
        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);

        assertNull(detection.coreId());
        assertNull(detection.version());
        assertTrue(detection.findings().stream().anyMatch(line -> line.contains("jar")),
                "должно быть видно, что jar не нашлось: " + detection.findings());
    }

    @Test
    void unknownJarKeepsMainClassInFindings(@TempDir Path dir) throws IOException {
        TestJars.withManifest(dir.resolve("server.jar"), "com.example.Main");

        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);

        assertNull(detection.coreId());
        assertTrue(detection.findings().stream().anyMatch(
                line -> line.contains("Main-Class: com.example.Main")),
                "ошибка должна показывать Main-Class: " + detection.findings());
    }
}

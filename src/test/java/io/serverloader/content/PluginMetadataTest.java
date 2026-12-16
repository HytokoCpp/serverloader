package io.serverloader.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginMetadataTest {

    @Test
    void readsBukkitPluginYmlWithListsAndScalars(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, Map.of("plugin.yml", """
                name: ViaVersion
                version: 5.13.0
                main: com.viaversion.viaversion.ViaVersionPlugin
                api-version: 1.20
                depend: [Vault]
                softdepend:
                  - ProtocolLib
                  - PlaceholderAPI
                """));

        PluginMetadata metadata = PluginMetadata.read(jar);

        assertEquals("plugin.yml", metadata.format());
        assertEquals("ViaVersion", metadata.name());
        assertEquals("5.13.0", metadata.version());
        assertEquals("com.viaversion.viaversion.ViaVersionPlugin", metadata.main());
        assertEquals("1.20", metadata.apiVersion());
        assertEquals(java.util.List.of("Vault"), metadata.depend());
        assertEquals(java.util.List.of("ProtocolLib", "PlaceholderAPI"), metadata.softdepend());
    }

    @Test
    void readsPaperDependenciesAndFallsBackToPaperYml(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, Map.of("paper-plugin.yml", """
                name: FastStats
                version: 2.0
                main: dev.faststats.FastStatsPaper
                api-version: '1.21'
                dependencies:
                  server:
                    Vault:
                      load: BEFORE
                      required: true
                    PlaceholderAPI:
                      load: AFTER
                      required: false
                """));

        PluginMetadata metadata = PluginMetadata.read(jar);

        assertEquals("paper-plugin.yml", metadata.format());
        assertEquals("FastStats", metadata.name());
        assertEquals("dev.faststats.FastStatsPaper", metadata.main());
        assertEquals(java.util.List.of("Vault"), metadata.depend());
        assertEquals(java.util.List.of("PlaceholderAPI"), metadata.softdepend());
    }

    @Test
    void mergesBothMetadataFiles(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, Map.of(
                "plugin.yml", "name: Both\nversion: 1.0\nmain: a.B\n",
                "paper-plugin.yml", """
                        name: Both
                        version: 1.0
                        main: a.B
                        dependencies:
                          server:
                            Required:
                              required: true
                            Optional:
                              required: false
                        """));

        PluginMetadata metadata = PluginMetadata.read(jar);

        assertEquals("plugin.yml + paper-plugin.yml", metadata.format());
        assertEquals(java.util.List.of("Required"), metadata.depend());
        assertEquals(java.util.List.of("Optional"), metadata.softdepend());
    }

    @Test
    void missingMetadataIsAClearError(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, Map.of("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n"));

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> PluginMetadata.read(jar));

        assertTrue(error.getMessage().contains("plugin.yml"));
        assertTrue(PluginMetadata.readQuietly(jar).isEmpty());
    }

    private static Path jar(Path dir, Map<String, String> entries) throws IOException {
        Path jar = dir.resolve("plugin.jar");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return jar;
    }
}

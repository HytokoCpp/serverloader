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

    @Test
    void readsFabricModMetadataAndDependencies(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, Map.of("fabric.mod.json", """
                {
                  "schemaVersion": 1,
                  "id": "lithium",
                  "version": "0.15.3",
                  "name": "Lithium",
                  "depends": {
                    "minecraft": ">=1.21",
                    "fabricloader": ">=0.16",
                    "fabric-api": "*"
                  },
                  "recommends": {"sodium": "*"}
                }
                """));

        PluginMetadata metadata = PluginMetadata.read(jar);

        assertEquals("fabric.mod.json", metadata.format());
        assertEquals("lithium", metadata.id());
        assertEquals("mod", metadata.kind());
        assertTrue(metadata.isMod());
        assertEquals("Lithium", metadata.name());
        assertEquals("0.15.3", metadata.version());
        assertEquals("fabric", metadata.loader());
        assertEquals(java.util.List.of("minecraft", "fabricloader", "fabric-api"), metadata.depend());
        assertEquals(java.util.List.of("sodium"), metadata.softdepend());
        assertTrue(PluginMetadata.platformDependency("minecraft"));
        assertTrue(PluginMetadata.platformDependency("fabricloader"));
    }

    @Test
    void readsQuiltModMetadata(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, Map.of("quilt.mod.json", """
                {
                  "schema_version": 1,
                  "quilt_loader": {
                    "id": "examplemod",
                    "version": "1.2.3",
                    "metadata": {"name": "Example Mod"},
                    "dependencies": [
                      {"id": "quilt_loader", "versions": ">=0.19"},
                      {"id": "minecraft", "versions": ">=1.21"},
                      {"id": "optionalmod", "versions": "*", "optional": true}
                    ]
                  }
                }
                """));

        PluginMetadata metadata = PluginMetadata.read(jar);

        assertEquals("quilt.mod.json", metadata.format());
        assertEquals("examplemod", metadata.id());
        assertEquals("Example Mod", metadata.name());
        assertEquals("1.2.3", metadata.version());
        assertEquals(java.util.List.of("quilt_loader", "minecraft"), metadata.depend());
        assertEquals(java.util.List.of("optionalmod"), metadata.softdepend());
    }

    @Test
    void readsForgeModsToml(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, Map.of("META-INF/mods.toml", """
                modLoader="javafml"
                loaderVersion="[47,)"
                license="MIT"

                [[mods]]
                modId="examplemod"
                version="1.0.0"
                displayName="Example Mod"

                [[dependencies.examplemod]]
                modId="forge"
                mandatory=true
                versionRange="[47,)"
                ordering="NONE"
                side="BOTH"

                [[dependencies.examplemod]]
                modId="minecraft"
                mandatory=true
                versionRange="[1.21,1.22)"
                ordering="NONE"
                side="BOTH"

                [[dependencies.examplemod]]
                modId="optionalmod"
                mandatory=false
                versionRange="[1.0,)"
                ordering="NONE"
                side="BOTH"
                """));

        PluginMetadata metadata = PluginMetadata.read(jar);

        assertEquals("META-INF/mods.toml", metadata.format());
        assertEquals("examplemod", metadata.id());
        assertEquals("mod", metadata.kind());
        assertEquals("Example Mod", metadata.name());
        assertEquals("1.0.0", metadata.version());
        assertEquals("javafml", metadata.loader());
        assertEquals(java.util.List.of("forge", "minecraft"), metadata.depend());
        assertEquals(java.util.List.of("optionalmod"), metadata.softdepend());
    }

    @Test
    void readsNeoForgeModsToml(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, Map.of("META-INF/neoforge.mods.toml", """
                modLoader="javafml"
                loaderVersion="[4,)"
                license="MIT"

                [[mods]]
                modId="neomod"
                version="2.0.0"
                displayName="Neo Mod"

                [[dependencies.neomod]]
                modId="neoforge"
                type="required"
                versionRange="[4,)"
                ordering="NONE"
                side="BOTH"
                """));

        PluginMetadata metadata = PluginMetadata.read(jar);

        assertEquals("META-INF/neoforge.mods.toml", metadata.format());
        assertEquals("neomod", metadata.id());
        assertEquals("Neo Mod", metadata.name());
        assertEquals("2.0.0", metadata.version());
        assertEquals(java.util.List.of("neoforge"), metadata.depend());
    }

    @Test
    void pluginKindStaysPlugin(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, Map.of("plugin.yml", "name: Vault\nversion: 1.0\nmain: a.V\n"));

        PluginMetadata metadata = PluginMetadata.read(jar);

        assertEquals("plugin", metadata.kind());
        assertEquals(false, metadata.isMod());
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

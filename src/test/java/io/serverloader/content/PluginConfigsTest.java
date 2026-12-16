package io.serverloader.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginConfigsTest {

    @Test
    void editsNestedScalarAndKeepsCommentsIndentAndQuotes(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.yml");
        Files.writeString(file, """
                # plugin config
                motd: "Hello" # shown in list
                limits:
                  max-homes: 5 # per player
                  names:
                    - one
                    - two
                list: [a, b]
                single: 'old'
                """);

        PluginConfigs.Edit edit = PluginConfigs.edit(List.of(file), "limits.max-homes", "12");
        PluginConfigs.write(edit);

        String text = Files.readString(file);
        assertTrue(text.contains("  max-homes: 12 # per player"));
        assertTrue(text.contains("# plugin config"));
        assertTrue(text.contains("- one"));
        assertTrue(text.contains("list: [a, b]"));
        assertTrue(text.contains("single: 'old'"));
        assertEquals("12", PluginConfigs.get(List.of(file), "limits.max-homes"));
        assertTrue(edit.diff().contains("-  max-homes: 5 # per player"));
        assertTrue(edit.diff().contains("+  max-homes: 12 # per player"));
    }

    @Test
    void preservesQuoteStyleAndQuotesUnsafeValues(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.yml");
        Files.writeString(file, """
                title: 'old title'
                plain: old
                number: 5
                """);

        PluginConfigs.write(PluginConfigs.edit(List.of(file), "title", "new title"));
        assertEquals("'new title'", line(Files.readString(file), "title"));

        PluginConfigs.write(PluginConfigs.edit(List.of(file), "plain", "a: b # c"));
        assertEquals("\"a: b # c\"", line(Files.readString(file), "plain"));

        assertEquals("5", PluginConfigs.get(List.of(file), "number"));
    }

    @Test
    void ambiguousKeyListsEveryPath(@TempDir Path dir) throws IOException {
        Path first = dir.resolve("plugins/A/config.yml");
        Path second = dir.resolve("config/B/config.yml");
        Files.createDirectories(first.getParent());
        Files.createDirectories(second.getParent());
        Files.writeString(first, "limits:\n  max: 1\n");
        Files.writeString(second, "limits:\n  max: 2\n");

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> PluginConfigs.find(List.of(first, second), "limits.max"));

        assertTrue(error.getMessage().contains(first.toString()));
        assertTrue(error.getMessage().contains(second.toString()));
    }

    @Test
    void corruptYamlIsReportedWithLineNumber(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.yml");
        Files.writeString(file, "a: 1\n  b: [unclosed\n");

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> PluginConfigs.find(List.of(file), "a"));

        assertTrue(error.getMessage().contains("Битый YAML"));
        assertTrue(error.getMessage().contains("строк"));
    }

    @Test
    void blockKeysCannotBeReplacedByScalar(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.yml");
        Files.writeString(file, "limits:\n  max: 1\n");

        assertThrows(ServerLoaderException.class,
                () -> PluginConfigs.edit(List.of(file), "limits", "oops"));
        assertFalse(Files.readString(file).contains("limits: oops"));
    }

    @Test
    void topLevelKeysFollowFileOrder(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.yml");
        Files.writeString(file, "# c\nmotd: x\nlimits:\n  max: 1\nlist:\n  - a\n");

        assertEquals(List.of("motd", "limits", "list"), PluginConfigs.topLevelKeys(file));
    }

    @Test
    void editsPropertiesKeepingCommentsSeparatorAndOrder(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("server.properties");
        Files.writeString(file, """
                # main settings
                motd = Hello world
                max-players=20

                # limits
                view-distance = 10
                """);

        PluginConfigs.Edit edit = PluginConfigs.editAny(List.of(file), "max-players", "30");
        PluginConfigs.write(edit);

        String text = Files.readString(file);
        assertTrue(text.contains("max-players=30"));
        assertTrue(text.contains("# main settings"));
        assertTrue(text.contains("motd = Hello world"));
        assertTrue(text.contains("view-distance = 10"));
        assertEquals("30", PluginConfigs.getAny(List.of(file), "max-players"));
        assertTrue(edit.diff().contains("-max-players=20"));
        assertTrue(edit.diff().contains("+max-players=30"));
    }

    @Test
    void propertiesEscapesAndCorruptFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.properties");
        Files.writeString(file, "path = old\n");
        PluginConfigs.write(PluginConfigs.editAny(List.of(file), "path", "a b\\c"));

        assertEquals("a b\\c", PluginConfigs.getAny(List.of(file), "path"));
        assertTrue(Files.readString(file).contains("path = a b\\\\c"));

        Path corrupt = dir.resolve("bad.properties");
        Files.writeString(corrupt, "broken=\\u12zz\n");
        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> PluginConfigs.getAny(List.of(corrupt), "broken"));
        assertTrue(error.getMessage().contains("properties"));
    }

    @Test
    void editsJsonScalarAndKeepsFormatting(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.json");
        Files.writeString(file, """
                {
                  "enabled": true,
                  "limits": {
                    "max-homes": 5,
                    "name": "old"
                  },
                  "list": [1, 2]
                }
                """);

        PluginConfigs.write(PluginConfigs.editAny(List.of(file), "limits.max-homes", "12"));
        PluginConfigs.write(PluginConfigs.editAny(List.of(file), "limits.name", "new value"));
        PluginConfigs.write(PluginConfigs.editAny(List.of(file), "enabled", "false"));

        String text = Files.readString(file);
        assertTrue(text.contains("    \"max-homes\": 12,"));
        assertTrue(text.contains("    \"name\": \"new value\""));
        assertTrue(text.contains("  \"enabled\": false,"));
        assertTrue(text.contains("  \"list\": [1, 2]"));
        assertEquals("12", PluginConfigs.getAny(List.of(file), "limits.max-homes"));
        assertThrows(ServerLoaderException.class,
                () -> PluginConfigs.editAny(List.of(file), "enabled", "yes"));
    }

    @Test
    void jsonArrayPathsAreNotAddressableAndCorruptIsRefused(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.json");
        Files.writeString(file, "{\"arr\": [{\"x\": 1}], \"n\": 2}\n");

        assertThrows(ServerLoaderException.class,
                () -> PluginConfigs.getAny(List.of(file), "arr.x"));
        Files.writeString(file, "{\"a\": 1,,}\n");
        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> PluginConfigs.getAny(List.of(file), "a"));
        assertTrue(error.getMessage().contains("JSON"));
    }

    @Test
    void editsTomlScalarInSectionAndKeepsComments(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.toml");
        Files.writeString(file, """
                title = "old" # top
                [limits]
                max-homes = 5 # per player
                name = 'player'

                [other]
                enabled = true
                """);

        PluginConfigs.write(PluginConfigs.editAny(List.of(file), "limits.max-homes", "12"));
        PluginConfigs.write(PluginConfigs.editAny(List.of(file), "title", "new title"));
        PluginConfigs.write(PluginConfigs.editAny(List.of(file), "other.enabled", "false"));

        String text = Files.readString(file);
        assertTrue(text.contains("max-homes = 12 # per player"));
        assertTrue(text.contains("title = \"new title\" # top"));
        assertTrue(text.contains("enabled = false"));
        assertEquals("12", PluginConfigs.getAny(List.of(file), "limits.max-homes"));
        assertEquals(List.of("title", "limits", "other"),
                PluginConfigs.topLevelKeysAny(file));
    }

    @Test
    void tomlRefusesBlocksAndCorruptFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("config.toml");
        Files.writeString(file, "[limits]\nmax-homes = 5\nlist = [\"a\", \"b\"]\n");

        assertThrows(ServerLoaderException.class,
                () -> PluginConfigs.editAny(List.of(file), "limits.list", "3"));

        Files.writeString(file, "[limits\nmax-homes = 5\n");
        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> PluginConfigs.getAny(List.of(file), "limits.max-homes"));
        assertTrue(error.getMessage().contains("TOML"));
        assertTrue(error.getMessage().contains("строка"));
    }

    @Test
    void ambiguousKeyAcrossFormatsListsEveryFile(@TempDir Path dir) throws IOException {
        Path yaml = dir.resolve("config.yml");
        Path json = dir.resolve("config.json");
        Files.writeString(yaml, "name: one\n");
        Files.writeString(json, "{\"name\": \"two\"}\n");

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> PluginConfigs.getAny(List.of(yaml, json), "name"));

        assertTrue(error.getMessage().contains(yaml.toString()));
        assertTrue(error.getMessage().contains(json.toString()));
    }

    private static String line(String text, String key) {
        return text.lines().filter(item -> item.startsWith(key + ":"))
                .map(item -> item.substring(key.length() + 1).trim())
                .findFirst().orElse("");
    }
}

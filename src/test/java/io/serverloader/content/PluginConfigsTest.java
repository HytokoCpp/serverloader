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

    private static String line(String text, String key) {
        return text.lines().filter(item -> item.startsWith(key + ":"))
                .map(item -> item.substring(key.length() + 1).trim())
                .findFirst().orElse("");
    }
}

package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerPropertiesTest {

    @Test
    void writesSensibleDefaults(@TempDir Path dir) throws IOException {
        ServerLayout layout = ServerLayout.of(dir);

        ServerProperties.createIfMissing(layout, 25565, "мой сервер");

        String content = Files.readString(layout.propertiesFile());
        assertTrue(content.contains("server-port=25565"));
        assertTrue(content.contains("motd=мой сервер"));
        assertTrue(content.contains("level-name=world"));
        assertTrue(content.contains("online-mode=true"));
    }

    @Test
    void neverOverwritesUserEdits(@TempDir Path dir) throws IOException {
        ServerLayout layout = ServerLayout.of(dir);
        Files.writeString(layout.propertiesFile(), "server-port=25570\n");

        ServerProperties.createIfMissing(layout, 25565, "motd");

        assertEquals("server-port=25570\n", Files.readString(layout.propertiesFile()));
        assertEquals(25570, ServerProperties.port(layout));
    }

    @Test
    void portFallsBackWhenFileIsMissing(@TempDir Path dir) {
        ServerLayout layout = ServerLayout.of(dir);

        assertEquals(25565, ServerProperties.port(layout));
        assertEquals(25566, ServerProperties.portOrDefault(layout, 25566));
    }

    @Test
    void parsesQuotedAndSpacedValues(@TempDir Path dir) throws IOException {
        ServerLayout layout = ServerLayout.of(dir);
        Files.writeString(layout.propertiesFile(), "# header\nserver-port = 25599 \n");

        assertEquals(25599, ServerProperties.port(layout));
    }

    @Test
    void updateKeepsCommentsOrderAndOtherKeys(@TempDir Path dir) throws IOException {
        ServerLayout layout = ServerLayout.of(dir);
        Files.writeString(layout.propertiesFile(), """
                # комментарий пользователя
                server-port=25565
                motd=мой сервер
                enable-rcon=false
                """);

        ServerProperties.update(layout, java.util.Map.of(
                "enable-rcon", "true",
                "rcon.password", "abc123",
                "rcon.port", "25575"));

        String content = Files.readString(layout.propertiesFile());
        assertTrue(content.contains("# комментарий пользователя"));
        assertTrue(content.indexOf("server-port=25565") < content.indexOf("motd=мой сервер"));
        assertTrue(content.indexOf("motd=мой сервер") < content.indexOf("enable-rcon=true"));
        assertTrue(content.contains("enable-rcon=true"));
        assertTrue(content.contains("rcon.password=abc123"));
        assertTrue(content.contains("rcon.port=25575"));
        assertEquals("abc123", ServerProperties.value(layout.propertiesFile(), "rcon.password"));
        assertEquals("мой сервер", ServerProperties.value(layout.propertiesFile(), "motd"));
    }

    @Test
    void updateCreatesFileAndValueReturnsNullForMissingKey(@TempDir Path dir) {
        ServerLayout layout = ServerLayout.of(dir);

        ServerProperties.update(layout, java.util.Map.of("enable-rcon", "true"));

        assertEquals("true", ServerProperties.value(layout.propertiesFile(), "enable-rcon"));
        assertEquals(null, ServerProperties.value(layout.propertiesFile(), "nope"));
        assertEquals(null, ServerProperties.value(dir.resolve("missing.properties"), "nope"));
    }

    @Test
    void removeKeepsCommentsBlankLinesAndNeighbourKeys(@TempDir Path dir) throws IOException {
        ServerLayout layout = ServerLayout.of(dir);
        Files.writeString(layout.propertiesFile(), """
                # header
                motd=keep me

                enable-rcon=false
                rcon.password=secret
                # tail
                server-port=25565
                """);

        ServerProperties.remove(layout, java.util.Set.of("enable-rcon", "rcon.password"));

        String content = Files.readString(layout.propertiesFile());
        assertTrue(content.contains("# header"));
        assertTrue(content.contains("motd=keep me"));
        assertTrue(content.lines().anyMatch(String::isBlank));
        assertTrue(content.contains("# tail"));
        assertTrue(content.contains("server-port=25565"));
        assertTrue(!content.contains("enable-rcon"));
        assertTrue(!content.contains("rcon.password"));
        assertEquals("keep me", ServerProperties.value(layout.propertiesFile(), "motd"));
    }

    @Test
    void entriesFollowFileOrderAndKeepValues(@TempDir Path dir) throws IOException {
        ServerLayout layout = ServerLayout.of(dir);
        Files.writeString(layout.propertiesFile(), """
                # comment
                motd=привет
                server-port=25565
                empty=
                """);

        var entries = ServerProperties.entries(layout.propertiesFile());

        assertEquals(java.util.List.of("motd", "server-port", "empty"),
                java.util.List.copyOf(entries.keySet()));
        assertEquals("привет", entries.get("motd"));
        assertEquals("", entries.get("empty"));
    }
}

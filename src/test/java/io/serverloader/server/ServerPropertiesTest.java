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
}

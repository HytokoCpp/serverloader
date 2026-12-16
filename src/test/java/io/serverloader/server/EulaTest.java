package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EulaTest {

    @Test
    void withoutAcceptanceFileSaysFalse(@TempDir Path dir) throws IOException {
        Eula.write(dir, false);

        String content = Files.readString(dir.resolve(ServerLayout.EULA_FILE));
        assertTrue(content.contains("eula=false"));
        assertFalse(Eula.isAccepted(dir));
    }

    @Test
    void acceptanceWritesTrue(@TempDir Path dir) {
        Eula.write(dir, true);

        assertTrue(Eula.isAccepted(dir));
    }

    @Test
    void runRefusesWhileEulaIsNotAccepted(@TempDir Path dir) {
        Eula.write(dir, false);
        ServerLayout layout = ServerLayout.of(dir);

        ServerLoaderException error = assertThrows(ServerLoaderException.class, () -> Eula.requireAccepted(layout));
        assertTrue(error.getMessage().contains("eula accept"));
    }

    @Test
    void acceptUpgradesExistingFalseFile(@TempDir Path dir) throws IOException {
        Eula.write(dir, false);
        Eula.accept(ServerLayout.of(dir));

        assertTrue(Eula.isAccepted(dir));
        assertTrue(Files.readString(dir.resolve(ServerLayout.EULA_FILE)).contains("eula=true"));
    }

    @Test
    void missingFileIsNotAccepted(@TempDir Path dir) {
        assertFalse(Eula.isAccepted(dir));
    }

    @Test
    void parsesTrueIgnoringCommentsAndCase(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve(ServerLayout.EULA_FILE), "# комментарий\neula = TRUE \n");

        assertTrue(Eula.isAccepted(dir));
    }
}

package io.serverloader.server;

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

class WorldsTest {

    @Test
    void listsMainDimensionAndBukkitWorlds(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("server.properties"), "level-name=world\n");
        write(dir.resolve("world/level.dat"), 10);
        write(dir.resolve("world/DIM-1/region/r.0.0.mca"), 20);
        write(dir.resolve("world/DIM1/region/r.0.0.mca"), 30);
        write(dir.resolve("world_nether/level.dat"), 40);
        write(dir.resolve("world_the_end/level.dat"), 50);
        write(dir.resolve("custom_nether/level.dat"), 60);
        ServerRegistry.Entry entry = entry(dir);

        List<Worlds.World> worlds = Worlds.list(entry);

        assertEquals(List.of("custom_nether", "world", "world/DIM-1", "world/DIM1",
                "world_nether", "world_the_end"), worlds.stream().map(Worlds.World::name).toList());
        assertEquals(Worlds.TYPE_OVERWORLD, Worlds.find(entry, "world").type());
        assertEquals(Worlds.TYPE_NETHER, Worlds.find(entry, "DIM-1").type());
        assertEquals(Worlds.TYPE_END, Worlds.find(entry, "DIM1").type());
        assertEquals(20, Worlds.find(entry, "world/DIM-1").bytes());
        assertEquals(1, Worlds.find(entry, "world/DIM-1").files());
        assertTrue(Worlds.find(entry, "world").inBackup());
        assertThrows(ServerLoaderException.class, () -> Worlds.find(entry, "nether"));
        assertThrows(ServerLoaderException.class, () -> Worlds.find(entry, "missing"));
    }

    @Test
    void deletionRemovesOnlySelectedWorld(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("server.properties"), "level-name=world\n");
        write(dir.resolve("world/level.dat"), 10);
        write(dir.resolve("world/DIM-1/data"), 20);
        write(dir.resolve("world_nether/level.dat"), 30);
        ServerRegistry.Entry entry = entry(dir);
        Worlds.World nether = Worlds.find(entry, "world_nether");

        Worlds.delete(entry, nether);

        assertFalse(Files.exists(dir.resolve("world_nether")));
        assertTrue(Files.exists(dir.resolve("world/level.dat")));
        assertTrue(Files.exists(dir.resolve("world/DIM-1/data")));
    }

    @Test
    void levelNameCannotEscapeServerFolder(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("server.properties"), "level-name=../../etc\n");
        ServerRegistry.Entry entry = entry(dir);

        assertThrows(ServerLoaderException.class, () -> Worlds.list(entry));
    }

    private static ServerRegistry.Entry entry(Path dir) {
        return new ServerRegistry.Entry("srv", ServerLayout.of(dir), null);
    }

    private static void write(Path file, int bytes) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[bytes]);
    }
}

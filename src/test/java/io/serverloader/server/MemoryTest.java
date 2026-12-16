package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.serverloader.cli.ServerLoaderException;
import org.junit.jupiter.api.Test;

class MemoryTest {

    @Test
    void parsesGigabytesAndMegabytes() {
        assertEquals(new Memory(2048, 2048), Memory.parse("2G"));
        assertEquals(new Memory(2048, 2048), Memory.parse("2048M"));
        assertEquals(new Memory(512, 512), Memory.parse("512"));
        assertEquals(new Memory(1024, 4096), Memory.parse("1G:4G"));
    }

    @Test
    void defaultIsTwoGigabytes() {
        assertEquals(new Memory(2048, 2048), Memory.parse("2G"));
        assertEquals("2G", Memory.parse("2G").toString());
        assertEquals("512M", Memory.parse("512M").toString());
    }

    @Test
    void rejectsNonsense() {
        assertThrows(ServerLoaderException.class, () -> Memory.parse("много"));
        assertThrows(ServerLoaderException.class, () -> Memory.parse("128M"));
        assertThrows(ServerLoaderException.class, () -> Memory.parse("4G:1G"));
    }

    @Test
    void formatsRanges() {
        assertEquals("1G:4G", Memory.parse("1G:4G").toString());
        assertEquals("2G", Memory.human(2048));
        assertEquals("1536M", Memory.human(1536));
    }
}

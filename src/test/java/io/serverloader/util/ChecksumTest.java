package io.serverloader.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ChecksumTest {

    private static final String ABC_MD5 = "900150983cd24fb0d6963f7d28e17f72";
    private static final String ABC_SHA1 = "a9993e364706816aba3e25717850c26c9cd0d89d";
    private static final String ABC_SHA256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @Test
    void verifiesFileAgainstEachAlgorithm(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("abc.txt");
        Files.writeString(file, "abc", StandardCharsets.UTF_8);

        assertTrue(Checksum.md5(ABC_MD5).verify(file));
        assertTrue(Checksum.sha1(ABC_SHA1).verify(file));
        assertTrue(Checksum.sha256(ABC_SHA256).verify(file));
        assertTrue(Checksum.sha256(ABC_SHA256).verify(file));
    }

    @Test
    void mismatchIsDetected(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("abc.txt");
        Files.writeString(file, "abc", StandardCharsets.UTF_8);

        assertFalse(Checksum.sha256("0".repeat(64)).verify(file));
    }

    @Test
    void normalizesValueAndAlgorithm() {
        assertEquals("sha256:abc", Checksum.sha256("  ABC ").toString());
        assertEquals(Checksum.Algorithm.SHA1, Checksum.Algorithm.fromId("SHA1"));
        assertThrows(IllegalArgumentException.class, () -> Checksum.Algorithm.fromId("crc32"));
    }
}

package io.serverloader.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HashingTest {

    private static final String ABC_SHA1 = "a9993e364706816aba3e25717850c26c9cd0d89d";
    private static final String ABC_SHA256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @Test
    void hashesKnownBytes() {
        byte[] abc = "abc".getBytes(StandardCharsets.UTF_8);
        assertEquals(ABC_SHA1, Hashing.sha1(abc));
        assertEquals(ABC_SHA256, Hashing.sha256(abc));
    }

    @Test
    void hashesFileContents(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("abc.txt");
        Files.writeString(file, "abc", StandardCharsets.UTF_8);

        assertEquals(ABC_SHA1, Hashing.sha1(file));
        assertEquals(ABC_SHA256, Hashing.sha256(file));
    }

    @Test
    void comparesIgnoringCaseAndSurroundingSpaces() {
        assertTrue(Hashing.matches(ABC_SHA256, ABC_SHA256.toUpperCase()));
        assertTrue(Hashing.matches(ABC_SHA1, "  " + ABC_SHA1 + " "));
        assertFalse(Hashing.matches(ABC_SHA1, ABC_SHA256));
    }
}

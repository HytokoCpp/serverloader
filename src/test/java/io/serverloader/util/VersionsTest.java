package io.serverloader.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VersionsTest {

    @Test
    void comparesNumericSegments() {
        assertTrue(Versions.compare("1.21.11", "1.21.9") > 0);
        assertTrue(Versions.compare("1.21.4", "1.21") > 0);
        assertEquals(0, Versions.compare("1.21", "1.21.0"));
    }

    @Test
    void understandsNewDateBasedScheme() {
        assertTrue(Versions.compare("26.4", "1.21.11") > 0);
        assertTrue(Versions.isAtLeast("26.4", "26.0"));
        assertFalse(Versions.isAtLeast("1.21.11", "26.0"));
    }

    @Test
    void prereleaseIsOlderThanRelease() {
        assertTrue(Versions.compare("1.21.11-pre3", "1.21.11") < 0);
        assertTrue(Versions.compare("26.4-rc-2", "26.4") < 0);
        assertFalse(Versions.isStable("1.21.11-rc1"));
        assertTrue(Versions.isStable("1.21.11"));
    }
}

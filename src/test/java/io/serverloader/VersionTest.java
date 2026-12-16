package io.serverloader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VersionTest {

    @Test
    void buildInfoIsPresent() {
        assertTrue(Version.VERSION.matches("\\d+\\.\\d+\\.\\d+"), Version.VERSION);
        assertFalse(Version.VERSION.isBlank());
        assertTrue(Version.CHANNEL.equals("dev") || Version.CHANNEL.equals("release"),
                Version.CHANNEL);
    }

    @Test
    void displaysReleaseAndDevWithOrWithoutCommit() {
        assertEquals("0.1.0 (abc1234, release)", Version.display("0.1.0", "abc1234", "release"));
        assertEquals("0.1.0 (release)", Version.display("0.1.0", "unknown", "release"));
        assertEquals("0.1.0 (abc1234)", Version.display("0.1.0", "abc1234", "dev"));
        assertEquals("0.1.0 (dev)", Version.display("0.1.0", null, "dev"));
    }

    @Test
    void currentBuildIsPrintable() {
        assertTrue(Version.display().matches("\\d+\\.\\d+\\.\\d+ .*"));
        assertTrue(Version.display().endsWith(")"));
    }
}

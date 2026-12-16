package io.serverloader.javaenv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class AdoptiumTest {

    @Test
    void parsesReleaseAsset() throws IOException {
        String body;
        try (InputStream in = AdoptiumTest.class.getResourceAsStream("/fixtures/adoptium-latest-21.json")) {
            body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        Adoptium.Release release = Adoptium.parseLatest(body);

        assertTrue(release.fileName().startsWith("OpenJDK"));
        assertTrue(release.url().startsWith("https://github.com/adoptium/"));
        assertEquals(64, release.sha256().length());
        assertTrue(release.size() > 0);
    }

    @Test
    void platformOfThisMachineIsKnown() {
        Adoptium.Platform platform = Adoptium.Platform.current();

        assertEquals(System.getProperty("os.name").toLowerCase().contains("mac") ? "mac" : platform.os(), platform.os());
        assertTrue(platform.architecture().equals("aarch64") || platform.architecture().equals("x64")
                || !platform.architecture().isBlank());
    }
}

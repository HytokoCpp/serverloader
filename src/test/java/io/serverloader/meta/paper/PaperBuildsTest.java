package io.serverloader.meta.paper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import io.serverloader.util.Versions;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaperBuildsTest {

    static String fixture(String name) throws IOException {
        try (InputStream in = PaperBuildsTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void parsesBuildsNewestFirst() throws IOException {
        List<PaperBuilds.Build> builds = PaperBuilds.parse(fixture("paper-builds-1.21.11.json"));

        assertFalse(builds.isEmpty());
        assertTrue(builds.getFirst().id() > builds.getLast().id());
        PaperBuilds.Build newest = builds.getFirst();
        assertEquals(64, newest.sha256().length());
        assertTrue(newest.url().startsWith("https://fill-data.papermc.io/"));
        assertEquals("paper-1.21.11-" + newest.id() + ".jar", newest.fileName());
        assertTrue(newest.isStable());
    }

    @Test
    void parsesVelocityBuilds() throws IOException {
        JsonObject root = Json.parse(fixture("velocity-builds.json"));
        List<PaperBuilds.Build> builds = PaperBuilds.parse(root.get("builds").toString());

        assertEquals(1, builds.size());
        assertTrue(builds.getFirst().fileName().startsWith("velocity-"));
    }

    @Test
    void flattensVersionGroupsAndFiltersPrereleases() throws IOException {
        List<String> versions = PaperBuilds.parseVersions(fixture("paper-versions.json"));

        assertTrue(versions.contains("1.21.11"));
        assertTrue(Versions.compare(versions.getFirst(), "1.21") >= 0);
        long stable = versions.stream().filter(Versions::isStable).count();
        assertTrue(stable > 0);
    }

    @Test
    void failsLoudlyWhenChecksumMissing() {
        String body = """
                [{"id": 7, "channel": "STABLE",
                  "downloads": {"server:default": {"name": "paper-1.jar", "url": "https://x/y.jar"}}}]
                """;
        assertThrows(ServerLoaderException.class, () -> PaperBuilds.parse(body));
    }
}

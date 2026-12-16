package io.serverloader.meta.purpur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Versions;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class PurpurBuildsTest {

    static String fixture(String name) throws IOException {
        try (InputStream in = PurpurBuildsTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void sortsVersionsNewestFirst() throws IOException {
        List<String> versions = PurpurBuilds.parseVersions(fixture("purpur-versions.json"));

        assertEquals("26.4", versions.getFirst());
        assertTrue(Versions.compare(versions.get(0), versions.get(versions.size() - 1)) > 0);
    }

    @Test
    void sortsBuildsByNumberNotAsText() throws IOException {
        List<String> builds = PurpurBuilds.parseBuildIds(fixture("purpur-builds-1.21.11.json"));

        assertEquals("2568", builds.getFirst());
        // текстом "999" оказался бы больше "2568", числом — нет
        assertTrue(Integer.parseInt(builds.getFirst()) > Integer.parseInt(builds.get(1)));
    }

    @Test
    void readsLatestAndMd5() throws IOException {
        assertEquals("2568", PurpurBuilds.latestBuild(fixture("purpur-builds-1.21.11.json")));
        assertEquals("b8d5402ef8e38bf60cabc6eeddb3fa18", PurpurBuilds.parseMd5(fixture("purpur-build-2568.json")));
    }

    @Test
    void missingMd5IsAnError() {
        assertThrows(ServerLoaderException.class, () -> PurpurBuilds.parseMd5("{\"project\":\"purpur\"}"));
    }
}

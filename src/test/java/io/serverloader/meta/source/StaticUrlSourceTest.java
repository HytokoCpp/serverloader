package io.serverloader.meta.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class StaticUrlSourceTest {

    static String fixture(String name) throws IOException {
        try (InputStream in = StaticUrlSourceTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void readsVersionsFromJsonAndSortsThem() throws IOException {
        List<String> versions = StaticUrlSource.parseVersions(fixture("static-url-versions.json"), "versions");

        assertEquals("1.21.11", versions.getFirst());
        assertEquals("1.16.5", versions.getLast());
        assertTrue(versions.contains("1.20.6"));
    }

    @Test
    void supportsNestedPath() {
        String body = """
                {"data": {"releases": ["1.8.8", "1.12.2"]}}
                """;

        List<String> versions = StaticUrlSource.parseVersions(body, "data.releases");

        assertEquals(List.of("1.12.2", "1.8.8"), versions);
    }

    @Test
    void supportsObjectsWithVersionField() {
        String body = """
                {"versions": [{"version": "1.20.1", "url": "x"}, {"id": "1.19.4"}]}
                """;

        List<String> versions = StaticUrlSource.parseVersions(body, "versions");

        assertEquals(List.of("1.20.1", "1.19.4"), versions);
    }

    @Test
    void missingPathIsAClearError() {
        RuntimeException error = assertThrows(RuntimeException.class,
                () -> StaticUrlSource.parseVersions("{\"other\": 1}", "versions"));
        assertTrue(error.getMessage().contains("versions"));
    }

    @Test
    void emptyListIsRejected() {
        assertThrows(RuntimeException.class, () -> StaticUrlSource.parseVersions("{\"versions\": []}", "versions"));
    }
}

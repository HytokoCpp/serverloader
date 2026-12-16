package io.serverloader.meta.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TemplatesTest {

    @Test
    void expandsAllPlaceholders() {
        String url = Templates.expand("https://x/{project}/{version}/{build}/file.jar",
                Map.of("project", "paper", "version", "1.21.11", "build", "133"));

        assertEquals("https://x/paper/1.21.11/133/file.jar", url);
    }

    @Test
    void unknownPlaceholderIsReportedWithName() {
        RuntimeException error = assertThrows(RuntimeException.class,
                () -> Templates.expand("https://x/{missing}", Map.of("version", "1.0")));
        assertTrue(error.getMessage().contains("missing"));
    }

    @Test
    void picksFirstMatchingName() {
        List<String> names = List.of("leaf-26.3-39.jar", "leaf-26.3-sources.zip");

        assertEquals("leaf-26.3-39.jar", Templates.pick(names, "leaf-.*\\.jar", "ассетами"));
    }

    @Test
    void picksFirstWhenNoRegexGiven() {
        assertEquals("a.jar", Templates.pick(List.of("a.jar", "b.jar"), null, "ассетами"));
    }

    @Test
    void noMatchListsAvailableNames() {
        RuntimeException error = assertThrows(RuntimeException.class,
                () -> Templates.pick(List.of("a.jar"), "b\\.jar", "ассетами"));
        assertTrue(error.getMessage().contains("a.jar"));
    }

    @Test
    void stripsPrefixCaseInsensitively() {
        assertEquals("26.3", Templates.stripPrefix("VER-26.3", "ver-"));
        assertEquals("26.3", Templates.stripPrefix("26.3", "ver-"));
    }
}

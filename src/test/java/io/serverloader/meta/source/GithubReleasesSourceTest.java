package io.serverloader.meta.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.meta.CoreDefinition;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class GithubReleasesSourceTest {

    static String fixture(String name) throws IOException {
        try (InputStream in = GithubReleasesSourceTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static CoreDefinition definition(String stripPrefix, String versionRegex) {
        String json = """
                {"id":"leaf","name":"Leaf","family":"paper","sourceType":"github-releases",
                 "source":{"repo":"Winds-Studio/Leaf"},
                 "versions":{"url":"https://api.github.com/repos/Winds-Studio/Leaf/releases"%s%s},
                 "artifact":{"template":"{url}","assetRegex":"leaf-.*\\\\.jar"},
                 "checksum":{"algo":"sha256","where":"sidecar"},"java":"minecraft"}
                """.formatted(
                stripPrefix == null ? "" : ",\"stripPrefix\":\"" + stripPrefix + "\"",
                versionRegex == null ? "" : ",\"versionRegex\":\"" + versionRegex.replace("\\", "\\\\") + "\"");
        return CoreDefinition.parse(com.google.gson.JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void readsVersionsFromTags() throws IOException {
        List<GithubReleasesSource.Release> releases =
                GithubReleasesSource.parseReleases(fixture("github-releases-leaf.json"), definition("ver-", null));

        assertFalse(releases.isEmpty());
        assertEquals("26.3", releases.getFirst().version());
        assertTrue(releases.getFirst().tag().startsWith("ver-"));
        assertTrue(releases.getFirst().assets().stream().anyMatch(asset -> asset.name().endsWith(".jar")));
    }

    @Test
    void versionComesFromRegexWhenTagIsNotAVersion() throws IOException {
        CoreDefinition gale = definition("", "^(\\d+\\.\\d+)");

        List<GithubReleasesSource.Release> releases =
                GithubReleasesSource.parseReleases(fixture("github-releases-gale.json"), gale);

        assertFalse(releases.isEmpty());
        assertTrue(releases.stream().allMatch(release -> release.version().matches("\\d+\\.\\d+")));
        assertEquals("26.2", releases.getFirst().version());
        assertTrue(releases.getFirst().tag().contains("26.2"));
    }

    @Test
    void rejectsTagsThatAreNotVersionsInsteadOfFailing() {
        CoreDefinition definition = definition("", "^(\\d+\\.\\d+)");

        assertNull(GithubReleasesSource.versionFromTag("v0.6.10", definition));
        assertEquals("26.2", GithubReleasesSource.versionFromTag("26.2-R2.3.0", definition));
    }

    @Test
    void stripsPrefixFromTag() {
        CoreDefinition definition = definition("ver-", null);

        assertEquals("26.3", GithubReleasesSource.versionFromTag("ver-26.3", definition));
        assertEquals("26.3", GithubReleasesSource.versionFromTag("26.3", definition));
    }

    @Test
    void picksAssetByRegex() throws IOException {
        List<GithubReleasesSource.Release> releases =
                GithubReleasesSource.parseReleases(fixture("github-releases-leaf.json"), definition("ver-", null));
        List<String> names = releases.getFirst().assets().stream().map(GithubReleasesSource.Asset::name).toList();

        String picked = Templates.pick(names, "leaf-.*\\.jar", "релизом");

        assertTrue(picked.startsWith("leaf-"));
        assertTrue(picked.endsWith(".jar"));
    }

    @Test
    void missingAssetIsAClearError() throws IOException {
        List<GithubReleasesSource.Release> releases =
                GithubReleasesSource.parseReleases(fixture("github-releases-leaf.json"), definition("ver-", null));
        List<String> names = releases.getFirst().assets().stream().map(GithubReleasesSource.Asset::name).toList();

        RuntimeException error = assertThrows(RuntimeException.class,
                () -> Templates.pick(names, "paperclip-.*\\.jar", "релизом"));
        assertTrue(error.getMessage().contains("нет файла"));
    }

    @Test
    void parsesChecksumSidecar() {
        assertEquals("a".repeat(64), GithubReleasesSource.parseChecksumBody("a".repeat(64) + "  leaf.jar"));
        assertEquals("b".repeat(40), GithubReleasesSource.parseChecksumBody("b".repeat(40)));
        assertThrows(RuntimeException.class, () -> GithubReleasesSource.parseChecksumBody("нет тут суммы"));
    }
}

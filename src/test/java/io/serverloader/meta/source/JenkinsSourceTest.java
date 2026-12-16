package io.serverloader.meta.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class JenkinsSourceTest {

    private static final String REGEX = "(?i)pufferfish.*\\.jar";

    static String fixture(String name) throws IOException {
        try (InputStream in = JenkinsSourceTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IOException("Нет фикстуры " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void keepsOnlySuccessfulBuildsWithMatchingArtifact() throws IOException {
        List<JenkinsSource.Build> builds =
                JenkinsSource.parseBuilds(fixture("jenkins-pufferfish.json"), REGEX, "pufferfish");

        assertFalse(builds.isEmpty());
        assertTrue(builds.stream().allMatch(build -> "SUCCESS".equalsIgnoreCase(build.result())));
        assertTrue(builds.stream().allMatch(build -> !build.artifacts().isEmpty()));
        assertTrue(builds.getFirst().number() > builds.getLast().number(), "новые сборки первыми");
    }

    @Test
    void artifactFileNameIsTheJar() throws IOException {
        List<JenkinsSource.Build> builds =
                JenkinsSource.parseBuilds(fixture("jenkins-pufferfish.json"), REGEX, "pufferfish");

        JenkinsSource.Artifact artifact = builds.getFirst().artifacts().getFirst();
        assertTrue(artifact.fileName().startsWith("pufferfish"));
        assertTrue(artifact.path().endsWith(artifact.fileName()));
    }

    @Test
    void buildsWithoutMatchingArtifactAreSkipped() throws IOException {
        List<JenkinsSource.Build> builds =
                JenkinsSource.parseBuilds(fixture("jenkins-pufferfish.json"), "paperclip-.*\\.zip", "pufferfish");

        assertTrue(builds.isEmpty(), "сборки без подходящего файла не попадают в список");
    }

    @Test
    void failedBuildIsSkipped() {
        String body = """
                {"builds": [
                  {"number": 5, "result": "FAILURE", "artifacts": []},
                  {"number": 4, "result": "SUCCESS", "artifacts": [{"fileName": "core.jar", "relativePath": "core.jar"}]}
                ]}
                """;

        List<JenkinsSource.Build> builds = JenkinsSource.parseBuilds(body, "core\\.jar", "test");

        assertEquals(1, builds.size());
        assertEquals(4, builds.getFirst().number());
    }

    @Test
    void brokenJenkinsResponseIsReported() {
        assertThrows(RuntimeException.class,
                () -> JenkinsSource.parseBuilds("[]", REGEX, "pufferfish"));
    }
}

package io.serverloader.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.util.Checksum;
import java.util.List;
import org.junit.jupiter.api.Test;

class ServerInstallerTest {

    /** Заглушка вместо сети: ровно те версии, которые «есть» у источника. */
    private static final class StubProvider implements CoreProvider {

        private final List<String> versions;

        private StubProvider(List<String> versions) {
            this.versions = versions;
        }

        @Override
        public CoreDefinition definition() {
            return CoreDefinition.parse(com.google.gson.JsonParser.parseString("""
                    {"id":"paper","name":"Paper","family":"paper","sourceType":"papermc-v3",
                     "source":{"project":"paper"},
                     "versions":{"url":"https://fill.papermc.io/v3/projects/paper"},
                     "artifact":{"template":"{url}"},
                     "checksum":{"algo":"sha256","where":"response"},"java":"minecraft"}
                    """).getAsJsonObject());
        }

        @Override
        public List<String> listVersions() {
            return versions;
        }

        @Override
        public List<String> listBuilds(String version) {
            return List.of("133");
        }

        @Override
        public CoreArtifact resolve(String version, String build) {
            return new CoreArtifact(version, "133", "https://example/x.jar", Checksum.sha256("a".repeat(64)),
                    "x.jar", 21, InstallKind.JAR);
        }
    }

    @Test
    void latestIsResolvedThroughProvider() {
        CoreProvider provider = new StubProvider(List.of("26.4", "1.21.11"));

        assertEquals("26.4", ServerInstaller.resolveVersion(provider, "latest"));
        assertEquals("26.4", ServerInstaller.resolveVersion(provider, null));
    }

    @Test
    void exactVersionIsKept() {
        CoreProvider provider = new StubProvider(List.of("26.4", "1.21.11"));

        assertEquals("1.21.11", ServerInstaller.resolveVersion(provider, "1.21.11"));
    }

    @Test
    void unknownVersionPointsToCoresCommand() {
        CoreProvider provider = new StubProvider(List.of("26.4"));

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> ServerInstaller.resolveVersion(provider, "1.0.0"));

        assertTrue(error.getMessage().contains("cores versions"));
    }

    @Test
    void fabricGetsItsOwnJarName() {
        CoreArtifact fabric = new CoreArtifact("1.21.11", "0.20.1", "https://example/i.jar",
                Checksum.sha1("b".repeat(40)), "fabric-installer.jar", 21, InstallKind.FABRIC_INSTALLER);
        CoreArtifact paper = new CoreArtifact("1.21.11", "133", "https://example/p.jar",
                Checksum.sha256("c".repeat(64)), "paper.jar", 21, InstallKind.JAR);

        assertEquals("fabric-server-launch.jar", ServerInstaller.jarFileName(fabric));
        assertEquals("server.jar", ServerInstaller.jarFileName(paper));
    }
}

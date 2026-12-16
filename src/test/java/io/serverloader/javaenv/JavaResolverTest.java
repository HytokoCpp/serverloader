package io.serverloader.javaenv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.Config;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JavaResolverTest {

    @TempDir
    Path javasDir;

    @BeforeEach
    void setUp() {
        javasDir = javasDir.resolve("javas");
    }

    private Path fakeJdk(int major, String version) throws IOException {
        Path home = javasDir.resolve(Integer.toString(major));
        Files.createDirectories(home.resolve("bin"));
        Files.createFile(JavaRuntime.javaExecutable(home));
        Files.writeString(home.resolve("release"), "JAVA_VERSION=\"" + version + "\"\n");
        return home;
    }

    private JavaResolver resolver(Config config) {
        return new JavaResolver(new InstalledJavas(javasDir), config, Optional::empty);
    }

    @Test
    void explicitJavaWins() throws IOException {
        fakeJdk(21, "21.0.1");
        fakeJdk(25, "25.0.2");

        JavaResolver.Choice choice = resolver(Config.defaults()).resolve("21", 25);

        assertEquals(21, choice.runtime().major());
        assertEquals(JavaResolver.Source.EXPLICIT, choice.source());
    }

    @Test
    void explicitPathToJdkHomeWorks() throws IOException {
        Path home = fakeJdk(21, "21.0.1");

        JavaResolver.Choice choice = resolver(Config.defaults()).resolve(home.toString(), null);

        assertEquals(21, choice.runtime().major());
        assertEquals(JavaResolver.Source.EXPLICIT, choice.source());
    }

    @Test
    void coreRequirementBeatsConfig() throws IOException {
        fakeJdk(21, "21.0.1");
        fakeJdk(25, "25.0.2");

        JavaResolver.Choice choice = resolver(new Config(1, 25)).resolve("auto", 21);

        assertEquals(21, choice.runtime().major());
        assertEquals(JavaResolver.Source.CORE, choice.source());
    }

    @Test
    void newerInstalledCoversOlderRequirement() throws IOException {
        fakeJdk(25, "25.0.2");

        JavaResolver.Choice choice = resolver(Config.defaults()).resolve(null, 21);

        assertEquals(25, choice.runtime().major());
        assertTrue(choice.note().contains("21"));
    }

    @Test
    void configDefaultIsUsedWithoutRequirement() throws IOException {
        fakeJdk(21, "21.0.1");
        fakeJdk(25, "25.0.2");

        JavaResolver.Choice choice = resolver(new Config(1, 21)).resolve("auto", null);

        assertEquals(21, choice.runtime().major());
        assertEquals(JavaResolver.Source.CONFIG, choice.source());
    }

    @Test
    void newestInstalledIsTheFallback() throws IOException {
        fakeJdk(21, "21.0.1");
        fakeJdk(25, "25.0.2");

        JavaResolver.Choice choice = resolver(Config.defaults()).resolve(null, null);

        assertEquals(25, choice.runtime().major());
        assertEquals(JavaResolver.Source.INSTALLED, choice.source());
    }

    @Test
    void systemJavaIsLastResort() throws IOException {
        Path systemHome = fakeJdk(25, "25.0.2");
        JavaRuntime system = JavaRuntime.of(systemHome);
        Path emptyJavas = javasDir.resolve("empty");
        JavaResolver resolver = new JavaResolver(new InstalledJavas(emptyJavas), Config.defaults(),
                () -> Optional.of(system));

        JavaResolver.Choice choice = resolver.resolve(null, null);

        assertEquals(JavaResolver.Source.SYSTEM, choice.source());
        assertEquals(25, choice.runtime().major());
    }

    @Test
    void rangeTakesClosestToMinimumWithinBounds() throws IOException {
        fakeJdk(21, "21.0.1");
        fakeJdk(25, "25.0.2");

        JavaResolver.Choice choice = resolver(Config.defaults()).resolveRange("auto", 21, 22);

        assertEquals(21, choice.runtime().major());
        assertEquals(JavaResolver.Source.CORE, choice.source());
    }

    @Test
    void rangeSkipsJavaOutsideBounds() throws IOException {
        fakeJdk(25, "25.0.2");

        JavaResolver.Choice choice = resolver(Config.defaults()).resolveRange(null, 21, 26);

        assertEquals(25, choice.runtime().major());
    }

    @Test
    void explicitJavaOutsideRangeIsAClearError() throws IOException {
        fakeJdk(21, "21.0.1");
        fakeJdk(25, "25.0.2");

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> resolver(Config.defaults()).resolveRange("25", 21, 22));

        assertTrue(error.getMessage().contains("21-22"));
        assertTrue(error.getMessage().contains("java install"));
    }

    @Test
    void rangeWithoutSuitableJavaSuggestsInstall() throws IOException {
        fakeJdk(17, "17.0.9");

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> resolver(Config.defaults()).resolveRange("auto", 21, 22));

        assertTrue(error.getMessage().contains("java install 21"));
    }

    @Test
    void missingJavaGivesInstallHint() throws IOException {
        fakeJdk(17, "17.0.9");

        ServerLoaderException error = assertThrows(ServerLoaderException.class,
                () -> resolver(Config.defaults()).resolve(null, 25));

        assertTrue(error.getMessage().contains("java install 25"));
    }

    @Test
    void parsesMajorNumbersOnly() {
        assertEquals(21, JavaResolver.parseMajor("21"));
        assertEquals(25, JavaResolver.parseMajor("jdk25"));
        assertThrows(ServerLoaderException.class, () -> JavaResolver.parseMajor("latest"));
    }
}

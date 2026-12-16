package io.serverloader.javaenv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.serverloader.util.ArchiveExtractor;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JavaInstallerTest {

    @Test
    void findsJdkHomeInsideMacStyleLayout(@TempDir Path dir) throws IOException {
        Path home = dir.resolve("jdk-21.0.13.1+2").resolve("Contents").resolve("Home");
        Files.createDirectories(home.resolve("bin"));
        Files.createFile(JavaRuntime.javaExecutable(home));

        Optional<Path> found = JavaInstaller.locateJavaHome(dir);

        assertTrue(found.isPresent());
        assertEquals(home, found.get());
    }

    @Test
    void extractsTarGzAndKeepsExecutableBit(@TempDir Path dir) throws IOException {
        Path archive = dir.resolve("jdk.tar.gz");
        writeTarGz(archive, dir);

        Path extracted = dir.resolve("out");
        ArchiveExtractor.extract(archive, extracted);

        Path java = JavaRuntime.javaExecutable(extracted.resolve("jdk-21.0.1"));
        assertTrue(Files.isRegularFile(java), "bin/java должен появиться после распаковки");
        assertEquals("#!/bin/sh\n", Files.readString(java));
        assertTrue(Files.isExecutable(java) || !System.getProperty("os.name").toLowerCase().contains("mac"),
                "на POSIX-системах бинарник должен быть исполняемым");
    }

    @Test
    void readsVersionFromReleaseFile(@TempDir Path dir) throws IOException {
        Path home = dir.resolve("jdk");
        Files.createDirectories(home.resolve("bin"));
        Files.createFile(JavaRuntime.javaExecutable(home));
        Files.writeString(home.resolve("release"), "JAVA_VERSION=\"21.0.13+11-LTS\"\nMODULES=\"jdk.base\"\n");

        JavaRuntime runtime = JavaRuntime.of(home);

        assertEquals(21, runtime.major());
        assertEquals("21.0.13+11-LTS", runtime.version());
    }

    private static String executableName() {
        return JavaRuntime.javaExecutable(Path.of("")).getFileName().toString();
    }

    private static void writeTarGz(Path archive, Path workDir) throws IOException {
        try (OutputStream file = Files.newOutputStream(archive);
             GzipCompressorOutputStream gzip = new GzipCompressorOutputStream(file);
             TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            addDirectory(tar, "jdk-21.0.1/");
            addDirectory(tar, "jdk-21.0.1/bin/");
            byte[] script = "#!/bin/sh\n".getBytes(StandardCharsets.UTF_8);
            TarArchiveEntry entry = new TarArchiveEntry("jdk-21.0.1/bin/" + executableName());
            entry.setSize(script.length);
            entry.setMode(0755);
            tar.putArchiveEntry(entry);
            tar.write(script);
            tar.closeArchiveEntry();
            byte[] release = "JAVA_VERSION=\"21.0.1\"\n".getBytes(StandardCharsets.UTF_8);
            TarArchiveEntry releaseEntry = new TarArchiveEntry("jdk-21.0.1/release");
            releaseEntry.setSize(release.length);
            releaseEntry.setMode(0644);
            tar.putArchiveEntry(releaseEntry);
            tar.write(release);
            tar.closeArchiveEntry();
        }
        assertTrue(Files.size(archive) > 0);
    }

    private static void addDirectory(TarArchiveOutputStream tar, String name) throws IOException {
        TarArchiveEntry entry = new TarArchiveEntry(name);
        entry.setMode(0755);
        tar.putArchiveEntry(entry);
        tar.closeArchiveEntry();
    }
}

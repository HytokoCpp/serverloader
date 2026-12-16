package io.serverloader.javaenv;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.net.Downloader;
import io.serverloader.util.ArchiveExtractor;
import io.serverloader.util.Checksum;
import io.serverloader.util.Text;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Ставит JDK из Adoptium в {@code javas/<major>/}: скачивает, проверяет sha256,
 * распаковывает во временную папку и только потом подменяет целевую.
 */
public final class JavaInstaller {

    private final ServerLoaderHome home;
    private final Adoptium adoptium;
    private final Downloader downloader;

    public JavaInstaller(ServerLoaderHome home, Adoptium adoptium, Downloader downloader) {
        this.home = home;
        this.adoptium = adoptium;
        this.downloader = downloader;
    }

    public JavaRuntime install(int major) {
        InstalledJavas installed = new InstalledJavas(home.javasDir());
        Optional<JavaRuntime> existing = installed.find(major);
        if (existing.isPresent()) {
            System.out.println("JDK " + major + " уже установлен: " + existing.get().home());
            return existing.get();
        }
        Adoptium.Release release = adoptium.latest(major);
        System.out.println("Источник: Adoptium Temurin " + release.releaseName()
                + " (" + Text.bytes(release.size()) + ")");
        Path cached = downloader.fetch(release.url(), Checksum.sha256(release.sha256()), release.fileName(),
                home.cacheDir().resolve("javas"));
        return extractInto(cached, major);
    }

    JavaRuntime extractInto(Path archive, int major) {
        Path target = new InstalledJavas(home.javasDir()).targetDir(major);
        Path staging = home.javasDir().resolve(".staging-" + major + "-" + System.nanoTime());
        try {
            Files.createDirectories(staging);
            ArchiveExtractor.extract(archive, staging);
            Path javaHome = locateJavaHome(staging)
                    .orElseThrow(() -> new ServerLoaderException(
                            "В архиве " + archive.getFileName() + " не нашёлся bin/java"));
            Files.createDirectories(target.toAbsolutePath().getParent());
            deleteRecursively(target);
            if (javaHome.equals(staging)) {
                io.serverloader.util.AtomicFiles.move(staging, target);
            } else {
                io.serverloader.util.AtomicFiles.move(javaHome, target);
            }
            JavaRuntime runtime = JavaRuntime.of(target);
            System.out.println("Установлено: JDK " + runtime.display() + " → " + target);
            return runtime;
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось установить JDK " + major + ": " + e.getMessage(), e);
        } finally {
            deleteRecursively(staging);
        }
    }

    static Optional<Path> locateJavaHome(Path extractedRoot) throws IOException {
        String executable = JavaRuntime.javaExecutable(Path.of("")).getFileName().toString();
        try (Stream<Path> walk = Files.walk(extractedRoot, 6)) {
            return walk.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().equals(executable))
                    .filter(file -> file.getParent() != null && file.getParent().getFileName().toString().equals("bin"))
                    .map(file -> file.getParent().getParent())
                    .findFirst();
        }
    }

    static void deleteRecursively(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            walk.sorted(Comparator.reverseOrder()).forEach(entry -> {
                try {
                    Files.deleteIfExists(entry);
                } catch (IOException ignored) {
                    // не критично: мусор останется в javas/ с точкой в начале имени
                }
            });
        } catch (IOException ignored) {
            // то же самое
        }
    }
}

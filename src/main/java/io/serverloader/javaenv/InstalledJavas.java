package io.serverloader.javaenv;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** JDK, которые уже лежат в {@code javas/<major>/} дома утилиты. */
public final class InstalledJavas {

    private final Path javasDir;

    public InstalledJavas(Path javasDir) {
        this.javasDir = javasDir;
    }

    public List<JavaRuntime> list() {
        if (!Files.isDirectory(javasDir)) {
            return List.of();
        }
        List<JavaRuntime> runtimes = new ArrayList<>();
        try (Stream<Path> entries = Files.list(javasDir)) {
            entries.filter(Files::isDirectory)
                    .filter(dir -> !dir.getFileName().toString().startsWith("."))
                    .filter(JavaRuntime::looksLikeJdkHome)
                    .forEach(dir -> runtimes.add(JavaRuntime.of(dir)));
        } catch (IOException e) {
            return List.of();
        }
        runtimes.sort(Comparator.comparingInt(JavaRuntime::major).reversed());
        return runtimes;
    }

    public Optional<JavaRuntime> find(int major) {
        return list().stream().filter(runtime -> runtime.major() == major).findFirst();
    }

    /** Самая новая из установленных: используется, когда версия не задана и ядро не требует конкретную. */
    public Optional<JavaRuntime> newest() {
        return list().stream().max(Comparator.comparingInt(JavaRuntime::major));
    }

    public Optional<JavaRuntime> newestAtLeast(int major) {
        return list().stream()
                .filter(runtime -> runtime.major() >= major)
                .max(Comparator.comparingInt(JavaRuntime::major));
    }

    public Path javasDir() {
        return javasDir;
    }

    public Path targetDir(int major) {
        return javasDir.resolve(Integer.toString(major));
    }
}

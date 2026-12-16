package io.serverloader.javaenv;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Установленный JDK: мажорная версия, домашняя папка и путь к исполняемому файлу java. */
public record JavaRuntime(int major, String version, Path home, Path executable) {

    private static final Pattern RELEASE_VERSION = Pattern.compile("JAVA_VERSION=\"?([^\"\\n]+)\"?");

    public static JavaRuntime of(Path home) {
        Path executable = javaExecutable(home);
        return new JavaRuntime(detectMajor(home, executable), detectVersion(home), home, executable);
    }

    public static boolean looksLikeJdkHome(Path home) {
        return Files.isRegularFile(javaExecutable(home));
    }

    public static Path javaExecutable(Path home) {
        return home.resolve("bin").resolve(isWindows() ? "java.exe" : "java");
    }

    public String display() {
        return major + (version == null || version.isBlank() ? "" : " (" + version + ")");
    }

    private static int detectMajor(Path home, Path executable) {
        String release = detectVersion(home);
        if (release != null && !release.isBlank()) {
            Matcher matcher = Pattern.compile("^(\\d+)").matcher(release);
            if (matcher.find()) {
                int feature = Integer.parseInt(matcher.group(1));
                return feature == 1 ? 8 : feature;
            }
        }
        return executable == null ? -1 : probeMajor(executable);
    }

    /** Читает строку JAVA_VERSION из файла release, он есть у любого современного JDK. */
    public static String detectVersion(Path home) {
        Path releaseFile = home.resolve("release");
        if (!Files.isRegularFile(releaseFile)) {
            return null;
        }
        try {
            for (String line : Files.readAllLines(releaseFile)) {
                Matcher matcher = RELEASE_VERSION.matcher(line.trim());
                if (matcher.matches()) {
                    return matcher.group(1);
                }
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }

    /** Последний резерв: спрашиваем саму JVM. Нужен только для системных JDK без файла release. */
    static int probeMajor(Path executable) {
        try {
            Process process = new ProcessBuilder(executable.toString(), "-version").redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes());
            process.waitFor();
            Matcher matcher = Pattern.compile("version \"(\\d+)[.\"]").matcher(output);
            if (matcher.find()) {
                int feature = Integer.parseInt(matcher.group(1));
                return feature == 1 ? 8 : feature;
            }
        } catch (IOException e) {
            return -1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
        return -1;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    /** Ищет java в PATH — нужен как последний вариант выбора. */
    public static Optional<JavaRuntime> findOnPath() {
        String pathVar = System.getenv("PATH");
        if (pathVar == null || pathVar.isBlank()) {
            return Optional.empty();
        }
        String name = isWindows() ? "java.exe" : "java";
        List<String> candidates = List.of(pathVar.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator)));
        for (String dir : candidates) {
            if (dir.isBlank()) {
                continue;
            }
            Path candidate = Path.of(dir).resolve(name);
            if (Files.isRegularFile(candidate)) {
                try {
                    Path realHome = candidate.toRealPath().getParent().getParent();
                    if (looksLikeJdkHome(realHome) || Files.isRegularFile(realHome.resolve("release"))) {
                        return Optional.of(JavaRuntime.of(realHome));
                    }
                } catch (IOException ignored) {
                    // битый symlink в PATH — просто идём дальше
                }
            }
        }
        return Optional.empty();
    }
}

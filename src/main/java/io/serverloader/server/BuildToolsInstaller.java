package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.javaenv.JavaResolver;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.serverloader.net.Downloader;
import io.serverloader.net.Http;
import io.serverloader.util.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Spigot и CraftBukkit: готовых бинарников нет, поэтому BuildTools собирает ядро локально.
 * Сборка долгая (5-10 минут, первый раз дольше), поэтому вывод идёт потоком, процесс ограничен
 * таймаутом, а результат остаётся в кэше — повторный create/update не собирает заново.
 */
final class BuildToolsInstaller {

    private static final Duration BUILD_TIMEOUT = Duration.ofMinutes(30);

    private final ServerLoaderHome home;
    private final Downloader downloader;
    private final JavaResolver javaResolver;
    private final Http http;

    BuildToolsInstaller(ServerLoaderHome home, Downloader downloader, JavaResolver javaResolver, Http http) {
        this.home = home;
        this.downloader = downloader;
        this.javaResolver = javaResolver;
        this.http = http;
    }

    ServerInstaller.Installed install(ServerLayout layout, CoreDefinition definition, CoreArtifact artifact,
                                      String javaSpec) {
        String compile = Optional.ofNullable(definition.source().get("compile"))
                .filter(value -> !value.isBlank())
                .orElse(definition.id())
                .toUpperCase(Locale.ROOT);
        Path base = home.cacheDir().resolve("buildtools");
        Path workDir = base.resolve("work");
        Path outDir = base.resolve("out");
        Path built = findBuilt(outDir, definition.id(), artifact.version());
        if (built != null) {
            System.out.println("Сборка " + definition.name() + " " + artifact.version()
                    + " уже есть в кэше: " + built);
        } else {
            requireGit();
            Path tool = downloader.fetch(artifact.url(), artifact.checksum(), artifact.fileName(), base);
            int[] range = javaRange(definition, artifact);
            JavaResolver.Choice java = javaResolver.resolveRange(javaSpec, range[0], range[1]);
            System.out.println("Сборка " + definition.name() + " " + artifact.version() + " через BuildTools."
                    + " Это 5-10 минут (первый раз дольше: качаются исходники и зависимости)");
            System.out.println("  Java: " + java.describe());
            List<String> command = List.of(
                    java.runtime().executable().toString(),
                    "-jar", tool.toString(),
                    "--rev", artifact.version(),
                    "--compile", compile,
                    "--output-dir", outDir.toString(),
                    "--nogui");
            Path logFile = base.resolve("build-" + definition.id() + "-" + artifact.version() + ".log");
            InstallProcess.Output output = InstallProcess.run(command, workDir, BUILD_TIMEOUT,
                    "сборка " + definition.name(), logFile, BuildToolsInstaller::echo);
            if (output.timedOut()) {
                throw new ServerLoaderException("Сборка " + definition.name() + " " + artifact.version()
                        + " не уложилась в " + BUILD_TIMEOUT.toMinutes() + " минут. Лог: " + logFile);
            }
            if (output.exitCode() != 0) {
                throw new ServerLoaderException("BuildTools не смог собрать " + definition.name() + " "
                        + artifact.version() + " (код " + output.exitCode() + ")."
                        + "\nПоследние строки:\n" + output.tailText()
                        + "\nПолный лог: " + logFile + hint(output.tailText()));
            }
            built = findBuilt(outDir, definition.id(), artifact.version());
            if (built == null) {
                throw new ServerLoaderException("BuildTools завершился, но в " + outDir + " нет "
                        + definition.id() + "-" + artifact.version() + ".jar. Лог: " + logFile);
            }
        }
        Jars.require(built, artifact.fileName());
        Path jar = layout.jarFile(ServerInstaller.JAR_FILE);
        downloader.install(built, jar);
        System.out.println("Ядро установлено: " + jar);
        return new ServerInstaller.Installed(ServerInstaller.JAR_FILE, jar);
    }

    static Path findBuilt(Path outDir, String coreId, String version) {
        if (!Files.isDirectory(outDir)) {
            return null;
        }
        Path exact = outDir.resolve(coreId + "-" + version + ".jar");
        if (Files.isRegularFile(exact)) {
            return exact;
        }
        try (Stream<Path> entries = Files.list(outDir)) {
            return entries.filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString();
                        return name.startsWith(coreId + "-") && name.contains(version) && name.endsWith(".jar");
                    })
                    .sorted()
                    .findFirst()
                    .orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * BuildTools пускает только Java из диапазона javaVersions в {@code <versionsMeta>/<version>.json}
     * (номера классов: 65 → Java 21, 69 → Java 25). Если json не прочитался — нужна ровно та,
     * что просит ядро.
     */
    private int[] javaRange(CoreDefinition definition, CoreArtifact artifact) {
        String base = definition.source().get("versionsMeta");
        if (base != null && !base.isBlank()) {
            try {
                String body = http.getString(base.replaceAll("/+$", "") + "/" + artifact.version() + ".json");
                int[] range = parseJavaRange(body, artifact.javaMajor());
                if (range != null) {
                    return range;
                }
            } catch (RuntimeException ignored) {
                // нет метаданных версии — обойдёмся требованием ядра
            }
        }
        return new int[] {artifact.javaMajor(), artifact.javaMajor()};
    }

    /** Разбор javaVersions из {@code hub.spigotmc.org/versions/<rev>.json} в мажорные версии Java. */
    static int[] parseJavaRange(String body, int fallbackMajor) {
        try {
            JsonObject root = Json.parse(body);
            JsonArray versions = root.getAsJsonArray("javaVersions");
            if (versions == null || versions.size() < 2) {
                return null;
            }
            int min = classMajorToJava(versions.get(0).getAsInt());
            int max = classMajorToJava(versions.get(versions.size() - 1).getAsInt());
            return min <= max ? new int[] {min, max} : new int[] {max, min};
        } catch (RuntimeException e) {
            return null;
        }
    }

    static int classMajorToJava(int classMajor) {
        return classMajor <= 44 ? 1 : classMajor - 44;
    }

    /** Понятные подсказки по частым ошибкам BuildTools. */
    static String hint(String tail) {
        String lower = tail.toLowerCase(Locale.ROOT);
        if (lower.contains("requires java versions") || lower.contains("appropriate java version")) {
            return "\nПодсказка: BuildTools принимает только Java из диапазона версии — поставьте её:"
                    + " serverloader java install <major> (для 1.20.6 — 21, для 26.4 — 25)";
        }
        if (lower.contains("git") && (lower.contains("not found") || lower.contains("cannot run"))) {
            return "\nПодсказка: для BuildTools нужен git в PATH.";
        }
        if (lower.contains("could not resolve") || lower.contains("unknownhost") || lower.contains("connection")) {
            return "\nПодсказка: похоже на проблему сети — проверьте доступ к hub.spigotmc.org и repo.maven.apache.org.";
        }
        return "";
    }

    /** Печатаем вехи сборки, а не каждую строку maven-загрузки и progress-бар. */
    static void echo(String line) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("Progress (") || trimmed.matches("^[\\d.]+/?\\d* ?[kKmMgG]?[bB]?$")) {
            return;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("downloaded from") || lower.startsWith("downloading from")
                || lower.startsWith("[info]") || lower.startsWith("[warning]")
                || lower.startsWith("warning:") || lower.startsWith("openjdk")
                || trimmed.startsWith("{") || trimmed.startsWith("}") || trimmed.startsWith("\"")
                || lower.startsWith("patching ") || lower.startsWith("decompiling class")
                || lower.startsWith("info:  ") || lower.startsWith("extracting ")
                || lower.startsWith("extracted:") || lower.startsWith("considering ")
                || lower.startsWith("attempting to build minecraft with details")
                || trimmed.startsWith("/") || trimmed.startsWith("\tat ") || trimmed.startsWith("    ")) {
            return;
        }
        System.out.println("  " + trimmed);
    }

    private static void requireGit() {
        try {
            Process process = new ProcessBuilder("git", "--version").redirectErrorStream(true).start();
            process.getInputStream().readAllBytes();
            if (!process.waitFor(20, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new ServerLoaderException("BuildTools требует git, но 'git --version' завершился с ошибкой."
                        + "\nУстановите git и повторите create.");
            }
        } catch (IOException e) {
            throw new ServerLoaderException("BuildTools требует git, а его нет в PATH."
                    + "\nУстановите git и повторите create.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServerLoaderException("Проверка git прервана", e);
        }
    }
}

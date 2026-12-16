package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.javaenv.JavaRuntime;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.run.LaunchFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Forge и NeoForge ставятся официальным инсталлятором с {@code --installServer}: он качает
 * библиотеки и раскладывает запуск. После установки надо понять, чем запускать: в корне может
 * лежать jar (forge-...-shim.jar или forge-1.16.5-36.2.39.jar), а у NeoForge и свежих Forge —
 * только файл аргументов {@code libraries/.../unix_args.txt}.
 */
final class ForgeSetup {

    private static final Duration INSTALL_TIMEOUT = Duration.ofMinutes(20);

    private ForgeSetup() {
    }

    static String install(ServerLayout layout, String product, CoreArtifact artifact, Path installer,
                          JavaRuntime java) {
        System.out.println("Установка " + product + " " + artifact.build()
                + " инсталлятором: библиотеки скачиваются, обычно 1-2 минуты");
        List<String> command = List.of(
                java.executable().toString(),
                "-jar", installer.toAbsolutePath().toString(),
                "--installServer");
        Path logFile = layout.logsDir().resolve("install-" + artifact.version()
                + (artifact.build() == null ? "" : "-" + artifact.build()) + ".log");
        InstallProcess.Output output = InstallProcess.run(command, layout.dir(), INSTALL_TIMEOUT,
                "инсталлятор " + product, logFile, ForgeSetup::echo);
        if (output.timedOut()) {
            throw new ServerLoaderException("Инсталлятор " + product + " не уложился в "
                    + INSTALL_TIMEOUT.toMinutes() + " минут. Лог: " + logFile);
        }
        if (output.exitCode() != 0) {
            throw new ServerLoaderException("Инсталлятор " + product + " завершился с кодом " + output.exitCode()
                    + "\nПоследние строки:\n" + output.tailText() + "\nПолный лог: " + logFile);
        }
        String launch = detectLaunch(layout.dir());
        if (launch == null) {
            throw new ServerLoaderException("Инсталлятор " + product + " завершился, но в " + layout.dir()
                    + " не нашлось ни jar запуска, ни libraries/.../" + LaunchFiles.UNIX_ARGS
                    + "\nПолный лог: " + logFile);
        }
        if (launch.endsWith(".jar")) {
            Jars.require(layout.dir().resolve(launch), artifact.fileName());
        }
        System.out.println("Установлено: " + launch);
        return launch;
    }

    /** Оставляем только вехи установки: строки про каждую библиотеку слишком шумные. */
    static void echo(String line) {
        String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("considering library") || lower.startsWith("downloading library")
                || lower.startsWith("download completed") || lower.startsWith("extracting library")
                || lower.startsWith("extraction completed") || lower.startsWith("file ./libraries")
                || lower.startsWith("processor:") || lower.startsWith("mainclass:")
                || lower.startsWith("classpath:") || lower.startsWith("args:") || lower.startsWith("task:")
                || lower.startsWith("archive:") || lower.startsWith("extract:") || lower.startsWith("exec:")
                || lower.startsWith("created temporary directory") || lower.startsWith("using common thread-pool")
                || lower.startsWith("host:") || lower.startsWith("extracting:") || trimmed.startsWith("===")
                || trimmed.startsWith("Extracted ") || trimmed.startsWith("Patching ") || trimmed.startsWith("/")) {
            return;
        }
        System.out.println("  " + trimmed);
    }

    static String detectLaunch(Path dir) {
        Path root = dir;
        try (Stream<Path> entries = Files.list(root)) {
            Optional<String> jar = entries.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(".jar"))
                    .filter(name -> name.startsWith("forge-") || name.startsWith("neoforge-"))
                    .filter(name -> !name.contains("installer"))
                    .sorted(Comparator.comparing((String name) -> !name.contains("shim"))
                            .thenComparing(Comparator.naturalOrder()))
                    .findFirst();
            if (jar.isPresent()) {
                return jar.get();
            }
        } catch (IOException ignored) {
            return null;
        }
        Path libraries = dir.resolve("libraries");
        if (!Files.isDirectory(libraries)) {
            return null;
        }
        try (Stream<Path> walk = Files.walk(libraries, 6)) {
            Optional<Path> args = walk.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().equals(LaunchFiles.UNIX_ARGS))
                    .sorted()
                    .findFirst();
            if (args.isPresent()) {
                return dir.relativize(args.get()).toString().replace('\\', '/');
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }
}

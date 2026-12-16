package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.javaenv.JavaResolver;
import io.serverloader.javaenv.JavaRuntime;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.CoreProviders;
import io.serverloader.meta.InstallKind;
import io.serverloader.net.Downloader;
import io.serverloader.net.Http;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Установка и обновление ядра. Ядро всегда сначала едет в {@code cache/} и проверяется там,
 * и только проверенный файл атомарно подменяет рабочий jar — оборванная загрузка не оставит
 * сервер без запускаемого jar. Для ядер-инсталляторов (Fabric, Quilt, Forge, NeoForge, BuildTools)
 * здесь же запускается установка и определяется файл, которым сервер потом запускается.
 */
public final class ServerInstaller {

    public static final String JAR_FILE = "server.jar";
    public static final String FABRIC_LAUNCH_JAR = "fabric-server-launch.jar";
    public static final String QUILT_LAUNCH_JAR = "quilt-server-launch.jar";

    private static final Duration INSTALLER_TIMEOUT = Duration.ofMinutes(20);

    private final ServerLoaderHome home;
    private final CoreProviders providers;
    private final Downloader downloader;
    private final JavaResolver javaResolver;
    private final Http http;

    public ServerInstaller(ServerLoaderHome home, CoreProviders providers, Downloader downloader,
                           JavaResolver javaResolver, Http http) {
        this.home = home;
        this.providers = providers;
        this.downloader = downloader;
        this.javaResolver = javaResolver;
        this.http = http;
    }

    public record CreateRequest(
            String name,
            String core,
            String version,
            String build,
            Path dir,
            String java,
            Memory memory,
            boolean acceptEula,
            String motd,
            String channel) {
    }

    /** Что установилось: имя файла запуска относительно папки сервера и его абсолютный путь. */
    public record Installed(String jarFile, Path path) {
    }

    public record Result(ServerManifest manifest, ServerLayout layout, CoreArtifact artifact, boolean changed) {
    }

    public Result create(CreateRequest request) {
        ServerLayout layout = ServerLayout.of(request.dir());
        if (ServerManifest.exists(layout.manifestFile())) {
            throw new ServerLoaderException("Сервер уже есть в " + layout.dir()
                    + ". Обновить ядро: serverloader update " + request.name()
                    + "; другой сервер: create с другим именем или --dir");
        }
        CoreProvider provider = providers.get(request.core());
        CoreDefinition definition = provider.definition();
        String version = resolveVersion(provider, request.version());
        CoreArtifact artifact = provider.resolve(version, request.build(), request.channel());
        System.out.println("Ядро: " + definition.name() + " " + artifact.version()
                + (artifact.build() == null ? "" : " build " + artifact.build())
                + ", нужна Java " + artifact.javaMajor());

        try {
            Files.createDirectories(layout.dir());
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось создать папку " + layout.dir() + ": " + e.getMessage(), e);
        }

        Installed installed = install(layout, definition, artifact, request.java());

        int port = 25565;
        ServerProperties.createIfMissing(layout, port, request.motd());
        Eula.write(layout, request.acceptEula());

        ServerManifest manifest = ServerManifest.create(
                request.name(),
                provider.id(),
                artifact.version(),
                artifact.build(),
                installed.jarFile(),
                artifact.checksum() == null ? "none" : artifact.checksum().algorithm().id(),
                artifact.checksum() == null ? "" : artifact.checksum().value(),
                Profile.ofMemory(request.memory()).withJava(request.java()));
        manifest.write(layout.manifestFile());
        return new Result(manifest, layout, artifact, true);
    }

    public Result update(ServerLayout layout, ServerManifest manifest, String build) {
        if (RunningInfo.read(layout).map(info -> info.matchesRunningServer(layout.dir())).orElse(false)) {
            throw new ServerLoaderException("Сервер " + layout.name() + " запущен — остановите его перед update"
                    + " (serverloader stop " + layout.name() + ")");
        }
        CoreProvider provider = providers.get(manifest.core().id());
        CoreDefinition definition = provider.definition();
        CoreArtifact artifact = provider.resolve(manifest.core().version(), build, null);

        boolean sameBuild = artifact.build() == null
                ? manifest.core().build() == null
                : artifact.build().equals(manifest.core().build());
        boolean sameChecksum = manifest.jar() != null && (
                artifact.checksum() == null
                        ? manifest.jar().checksum() == null || manifest.jar().checksum().isBlank()
                        : artifact.checksum().value().equalsIgnoreCase(manifest.jar().checksum()));
        Path current = layout.jarFile(manifest.jarFile());
        if (sameBuild && sameChecksum && Files.isRegularFile(current)) {
            return new Result(manifest, layout, artifact, false);
        }

        Installed installed = install(layout, definition, artifact, manifest.profile(null).java());
        ServerManifest updated = manifest
                .withCore(new ServerManifest.Core(provider.id(), artifact.version(), artifact.build()))
                .withJar(new ServerManifest.Jar(installed.jarFile(),
                        artifact.checksum() == null ? "none" : artifact.checksum().algorithm().id(),
                        artifact.checksum() == null ? "" : artifact.checksum().value()));
        updated.write(layout.manifestFile());
        return new Result(updated, layout, artifact, true);
    }

    /** Скачивает и раскладывает ядро; способ зависит от install в каталоге. */
    public Installed install(ServerLayout layout, CoreDefinition definition, CoreArtifact artifact, String javaSpec) {
        Path cache = home.cacheDir().resolve("servers");
        return switch (artifact.kind()) {
            case JAR -> {
                Path jar = layout.jarFile(JAR_FILE);
                Path cached = downloader.fetch(artifact.url(), artifact.checksum(), artifact.fileName(), cache);
                Jars.require(cached, artifact.fileName());
                downloader.install(cached, jar);
                System.out.println("Ядро установлено: " + jar);
                yield new Installed(JAR_FILE, jar);
            }
            case FABRIC_INSTALLER -> {
                Path installer = downloader.fetch(artifact.url(), artifact.checksum(), artifact.fileName(), cache);
                runFabricInstaller(layout, artifact, installer, javaSpec);
                yield new Installed(FABRIC_LAUNCH_JAR, layout.jarFile(FABRIC_LAUNCH_JAR));
            }
            case QUILT_INSTALLER -> {
                Path installer = downloader.fetch(artifact.url(), artifact.checksum(), artifact.fileName(), cache);
                runQuiltInstaller(layout, artifact, installer, javaSpec);
                yield new Installed(QUILT_LAUNCH_JAR, layout.jarFile(QUILT_LAUNCH_JAR));
            }
            case PROFILE_INSTALLER -> {
                new ProfileInstaller(http, downloader).install(layout, definition, artifact, cache);
                yield new Installed(artifact.fileName(), layout.jarFile(artifact.fileName()));
            }
            case FORGE_INSTALLER -> {
                Path installer = downloader.fetch(artifact.url(), artifact.checksum(), artifact.fileName(), cache);
                JavaRuntime java = installerJava(javaSpec, artifact.javaMajor());
                String launch = ForgeSetup.install(layout, definition.name(), artifact, installer, java);
                yield new Installed(launch, layout.dir().resolve(launch));
            }
            case BUILD_TOOLS -> new BuildToolsInstaller(home, downloader, javaResolver, http)
                    .install(layout, definition, artifact, javaSpec);
        };
    }

    /** Java для установщика: не ниже нужной ядру и не ниже минимума самого инсталлятора. */
    private JavaRuntime installerJava(String javaSpec, int minimumMajor) {
        JavaResolver.Choice choice = javaResolver.resolve(javaSpec, minimumMajor);
        if (choice.runtime().major() < minimumMajor) {
            choice = javaResolver.resolve(null, minimumMajor);
        }
        return choice.runtime();
    }

    private void runFabricInstaller(ServerLayout layout, CoreArtifact artifact, Path installer, String javaSpec) {
        JavaRuntime java = installerJava(javaSpec, Math.max(8, artifact.javaMajor()));
        System.out.println("Сборка Fabric через инсталлятор (загрузчик " + artifact.build() + ")");
        List<String> command = new ArrayList<>(List.of(
                java.executable().toString(),
                "-jar", installer.toAbsolutePath().toString(),
                "server",
                "-dir", layout.dir().toAbsolutePath().toString(),
                "-mcversion", artifact.version(),
                "-loader", artifact.build(),
                "-downloadMinecraft"));
        Path logFile = layout.logsDir().resolve("install-fabric-" + artifact.version() + ".log");
        InstallProcess.Output output = InstallProcess.run(command, layout.dir(), INSTALLER_TIMEOUT,
                "инсталлятор Fabric", logFile, ServerInstaller::echoInstaller);
        requireSuccess(output, "Инсталлятор Fabric", logFile);
        Path launch = layout.jarFile(FABRIC_LAUNCH_JAR);
        if (!Files.isRegularFile(launch)) {
            throw new ServerLoaderException("Инсталлятор Fabric не создал " + FABRIC_LAUNCH_JAR + " в " + layout.dir()
                    + "\nПолный лог: " + logFile);
        }
        Jars.require(launch, artifact.fileName());
        System.out.println("Fabric установлен: " + launch);
    }

    private void runQuiltInstaller(ServerLayout layout, CoreArtifact artifact, Path installer, String javaSpec) {
        JavaRuntime java = installerJava(javaSpec, Math.max(17, artifact.javaMajor()));
        System.out.println("Сборка Quilt через инсталлятор (загрузчик " + artifact.build() + ")");
        List<String> command = new ArrayList<>(List.of(
                java.executable().toString(),
                "-jar", installer.toAbsolutePath().toString(),
                "install", "server", artifact.version(), artifact.build(),
                "--install-dir=" + layout.dir().toAbsolutePath(),
                "--download-server"));
        Path logFile = layout.logsDir().resolve("install-quilt-" + artifact.version() + ".log");
        InstallProcess.Output output = InstallProcess.run(command, layout.dir(), INSTALLER_TIMEOUT,
                "инсталлятор Quilt", logFile, ServerInstaller::echoInstaller);
        requireSuccess(output, "Инсталлятор Quilt", logFile);
        Path launch = layout.jarFile(QUILT_LAUNCH_JAR);
        if (!Files.isRegularFile(launch)) {
            throw new ServerLoaderException("Инсталлятор Quilt не создал " + QUILT_LAUNCH_JAR + " в " + layout.dir()
                    + "\nПолный лог: " + logFile);
        }
        Jars.require(launch, artifact.fileName());
        System.out.println("Quilt установлен: " + launch);
    }

    private static void requireSuccess(InstallProcess.Output output, String what, Path logFile) {
        if (output.timedOut()) {
            throw new ServerLoaderException(what + " не уложился в " + INSTALLER_TIMEOUT.toMinutes()
                    + " минут. Лог: " + logFile);
        }
        if (output.exitCode() != 0) {
            throw new ServerLoaderException(what + " завершился с кодом " + output.exitCode()
                    + "\nПоследние строки:\n" + output.tailText() + "\nПолный лог: " + logFile);
        }
    }

    /** Инсталляторы Fabric/Quilt шумят скачиванием каждой библиотеки — оставляем вехи. */
    static void echoInstaller(String line) {
        String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("downloading library") || lower.startsWith("downloading library at")
                || trimmed.startsWith("\tat ") || trimmed.startsWith("/")) {
            return;
        }
        System.out.println("  " + trimmed);
    }

    /** Имя файла, которым запускается ядро; для Forge/NeoForge оно известно только после установки. */
    public static String jarFileName(CoreArtifact artifact) {
        return switch (artifact.kind()) {
            case FABRIC_INSTALLER -> FABRIC_LAUNCH_JAR;
            case QUILT_INSTALLER -> QUILT_LAUNCH_JAR;
            case PROFILE_INSTALLER -> artifact.fileName();
            default -> JAR_FILE;
        };
    }

    public static String resolveVersion(CoreProvider provider, String requested) {
        if (requested == null || requested.isBlank() || "latest".equalsIgnoreCase(requested)) {
            return provider.latestVersion();
        }
        String version = requested.trim();
        boolean known = provider.listVersions().stream().anyMatch(candidate -> candidate.equalsIgnoreCase(version));
        if (!known) {
            throw new ServerLoaderException("У ядра " + provider.definition().name() + " нет версии '" + version
                    + "'. Посмотреть доступные: serverloader cores versions " + provider.id());
        }
        return version;
    }

    /** Подсказка про новую версию: используется в update, чтобы не менять версию молча. */
    public String newerVersionHint(CoreProvider provider, ServerManifest manifest) {
        try {
            String latest = provider.latestVersion();
            if (io.serverloader.util.Versions.compare(latest, manifest.core().version()) > 0) {
                return latest;
            }
        } catch (RuntimeException e) {
            return null;
        }
        return null;
    }

    public Instant now() {
        return Instant.now();
    }
}

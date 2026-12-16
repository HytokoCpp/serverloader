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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/**
 * Установка и обновление ядра. Ядро всегда сначала едет в {@code cache/} и проверяется там,
 * и только проверенный файл атомарно подменяет рабочий jar — оборванная загрузка не оставит
 * сервер без запускаемого jar.
 */
public final class ServerInstaller {

    public static final String JAR_FILE = "server.jar";
    public static final String FABRIC_LAUNCH_JAR = "fabric-server-launch.jar";

    private final ServerLoaderHome home;
    private final CoreProviders providers;
    private final Downloader downloader;
    private final JavaResolver javaResolver;

    public ServerInstaller(ServerLoaderHome home, CoreProviders providers, Downloader downloader,
                           JavaResolver javaResolver) {
        this.home = home;
        this.providers = providers;
        this.downloader = downloader;
        this.javaResolver = javaResolver;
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

        install(layout, artifact, request.java());

        int port = 25565;
        ServerProperties.createIfMissing(layout, port, request.motd());
        Eula.write(layout, request.acceptEula());

        ServerManifest manifest = ServerManifest.create(
                request.name(),
                provider.id(),
                artifact.version(),
                artifact.build(),
                jarFileName(artifact),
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
        Path jarPath = layout.jarFile(jarFileName(artifact));
        if (sameBuild && sameChecksum && Files.isRegularFile(jarPath)) {
            return new Result(manifest, layout, artifact, false);
        }

        install(layout, artifact, manifest.profile(null).java());
        ServerManifest updated = manifest
                .withCore(new ServerManifest.Core(provider.id(), artifact.version(), artifact.build()))
                .withJar(new ServerManifest.Jar(jarFileName(artifact),
                        artifact.checksum() == null ? "none" : artifact.checksum().algorithm().id(),
                        artifact.checksum() == null ? "" : artifact.checksum().value()));
        updated.write(layout.manifestFile());
        return new Result(updated, layout, artifact, true);
    }

    /** Скачивает и раскладывает ядро; для Fabric прогоняет официальный инсталлятор. */
    public Path install(ServerLayout layout, CoreArtifact artifact, String javaSpec) {
        Path cache = home.cacheDir().resolve("servers");
        if (artifact.kind() == InstallKind.FABRIC_INSTALLER) {
            Path installer = downloader.fetch(artifact.url(), artifact.checksum(), artifact.fileName(), cache);
            runFabricInstaller(layout, artifact, installer, javaSpec);
            return layout.jarFile(FABRIC_LAUNCH_JAR);
        }
        Path jar = layout.jarFile(JAR_FILE);
        Path cached = downloader.fetch(artifact.url(), artifact.checksum(), artifact.fileName(), cache);
        requireJar(cached, artifact);
        downloader.install(cached, jar);
        System.out.println("Ядро установлено: " + jar);
        return jar;
    }

    private void runFabricInstaller(ServerLayout layout, CoreArtifact artifact, Path installer, String javaSpec) {
        JavaRuntime java = javaResolver.resolve(javaSpec, artifact.javaMajor()).runtime();
        System.out.println("Сборка Fabric через инсталлятор (загрузчик " + artifact.build() + ")");
        ProcessBuilder builder = new ProcessBuilder(
                java.executable().toString(),
                "-jar", installer.toAbsolutePath().toString(),
                "server",
                "-dir", layout.dir().toAbsolutePath().toString(),
                "-mcversion", artifact.version(),
                "-loader", artifact.build(),
                "-downloadMinecraft");
        builder.directory(layout.dir().toFile());
        builder.redirectErrorStream(true);
        try {
            Process process = builder.start();
            try (var reader = process.getInputStream()) {
                String output = new String(reader.readAllBytes());
                int exit = process.waitFor();
                output.lines()
                        .filter(line -> line.toLowerCase().contains("error") || line.contains("Successfully"))
                        .forEach(line -> System.out.println("  " + line));
                if (exit != 0) {
                    throw new ServerLoaderException("Инсталлятор Fabric завершился с кодом " + exit + "\n" + output);
                }
            }
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось запустить инсталлятор Fabric: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServerLoaderException("Установка Fabric прервана", e);
        }
        if (!Files.isRegularFile(layout.jarFile(FABRIC_LAUNCH_JAR))) {
            throw new ServerLoaderException("Инсталлятор Fabric не создал "
                    + FABRIC_LAUNCH_JAR + " в " + layout.dir());
        }
        requireJar(layout.jarFile(FABRIC_LAUNCH_JAR), artifact);
        System.out.println("Fabric установлен: " + layout.jarFile(FABRIC_LAUNCH_JAR));
    }

    /** GitHub и Jenkins иногда отдают LFS-указатель или zip с маппингами вместо jar. */
    private static void requireJar(Path file, CoreArtifact artifact) {
        if (io.serverloader.util.JarCheck.isValidJar(file)) {
            return;
        }
        throw new ServerLoaderException("Скачанный файл не является jar: "
                + io.serverloader.util.JarCheck.describe(file) + " (ядро " + artifact.fileName() + ")."
                + "\nИсточник мог отдать Git LFS-указатель, HTML-заглушку или архив без манифеста."
                + " Файл есть в cache/ — его можно посмотреть глазами.");
    }

    public static String jarFileName(CoreArtifact artifact) {
        return artifact.kind() == InstallKind.FABRIC_INSTALLER ? FABRIC_LAUNCH_JAR : JAR_FILE;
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

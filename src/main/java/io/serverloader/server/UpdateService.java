package io.serverloader.server;

import io.serverloader.backup.BackupService;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.javaenv.JavaResolver;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.CoreProviders;
import io.serverloader.meta.InstallKind;
import io.serverloader.run.ProcessControl;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * План и выполнение перехода на другую версию игры. План ничего не меняет; выполнение сначала
 * останавливает сервер (если разрешено), делает обычный бэкап, сохраняет точку отката и только
 * потом подменяет jar. Мир, конфиги, плагины и моды не трогаются.
 */
public final class UpdateService {

    private final ServerLoaderHome home;
    private final ServerInstaller installer;
    private final JavaResolver javaResolver;
    private final BackupService backupService;

    public UpdateService(ServerLoaderHome home, ServerInstaller installer, JavaResolver javaResolver) {
        this.home = home;
        this.installer = installer;
        this.javaResolver = javaResolver;
        this.backupService = new BackupService(home);
    }

    public record Plan(ServerRegistry.Entry entry, CoreDefinition definition, CoreArtifact artifact,
                       int currentJava, boolean sameBuild, boolean sameChecksum, boolean jarPresent,
                       boolean noChange) {
    }

    public record Result(Plan plan, ServerManifest manifest, ServerInstaller.Installed installed,
                         Path backup, UpdateRollback.Point rollback, boolean stopped) {
    }

    public record RollbackResult(UpdateRollback.Point point, Path backup, boolean stopped) {
    }

    public Plan plan(ServerRegistry.Entry entry, CoreProvider provider, String targetVersion,
                      String build) {
        ServerManifest manifest = entry.manifest();
        CoreDefinition definition = provider.definition();
        if (definition.install() == InstallKind.FORGE_INSTALLER && targetVersion != null) {
            throw new ServerLoaderException("update --to не поддерживает Forge/NeoForge: инсталлятор"
                    + " меняет libraries, и точка отката не вернёт их.\n"
                    + "Поставьте отдельный сервер: serverloader create <имя> --core "
                    + definition.id() + " --version " + targetVersion);
        }
        String version = targetVersion == null || targetVersion.isBlank()
                ? manifest.core().version() : targetVersion.trim();
        if (targetVersion != null) {
            List<String> versions = provider.listVersions();
            boolean known = versions.stream().anyMatch(candidate -> candidate.equalsIgnoreCase(version));
            if (!known) {
                throw new ServerLoaderException("У ядра " + definition.name() + " нет версии '" + version
                        + "'. Доступные: serverloader cores versions " + definition.id());
            }
        }
        CoreArtifact artifact;
        try {
            artifact = provider.resolve(version, build, null);
        } catch (ServerLoaderException e) {
            throw new ServerLoaderException("Не удалось подобрать сборку " + definition.name()
                    + " " + version + ": " + e.getMessage()
                    + "\nupdate --to работает с каналом STABLE; для alpha нужен отдельный сервер.",
                    e);
        }
        int currentJava = definition.javaRequirement().resolve(manifest.core().version());
        boolean sameBuild = artifact.build() == null
                ? manifest.core().build() == null
                : artifact.build().equals(manifest.core().build());
        boolean sameChecksum = manifest.jar() != null && (artifact.checksum() == null
                ? manifest.jar().checksum() == null || manifest.jar().checksum().isBlank()
                : artifact.checksum().value().equalsIgnoreCase(manifest.jar().checksum()));
        boolean jarPresent = Files.isRegularFile(entry.layout().jarFile(manifest.jarFile()));
        boolean noChange = version.equalsIgnoreCase(manifest.core().version())
                && sameBuild && sameChecksum && jarPresent;
        return new Plan(entry, definition, artifact, currentJava, sameBuild, sameChecksum,
                jarPresent, noChange);
    }

    public static boolean requireStopped(ServerRegistry.Entry entry, boolean allowStop) {
        if (!ProcessControl.isRunning(entry.layout())) {
            return false;
        }
        if (!allowStop) {
            throw new ServerLoaderException("Сервер " + entry.name() + " запущен — остановите его"
                    + " перед обновлением (serverloader stop " + entry.name()
                    + ") или добавьте --stop");
        }
        ProcessControl.StopResult result = ProcessControl.stop(entry.layout());
        if (result == ProcessControl.StopResult.FAILED) {
            throw new ServerLoaderException("Не удалось остановить " + entry.name()
                    + ". Остановите вручную и повторите");
        }
        return true;
    }

    public Optional<BackupService.CreateResult> backup(ServerRegistry.Entry entry, boolean skip,
                                                       BackupService.Progress progress) {
        if (skip) {
            return Optional.empty();
        }
        return Optional.of(backupService.create(entry, 0, progress));
    }

    public Result apply(Plan plan, boolean skipBackup, boolean allowStop,
                        BackupService.Progress progress) {
        ServerRegistry.Entry entry = plan.entry();
        ServerManifest manifest = entry.manifest();
        boolean stopped = requireStopped(entry, allowStop);
        Optional<BackupService.CreateResult> backup = backup(entry, skipBackup, progress);
        UpdateRollback.Point point = UpdateRollback.save(entry.layout(), manifest);
        try {
            ServerInstaller.Installed installed = installer.install(entry.layout(), plan.definition(),
                    plan.artifact(), manifest.profile(null).java());
            ServerManifest updated = manifest
                    .withCore(new ServerManifest.Core(plan.definition().id(),
                            plan.artifact().version(), plan.artifact().build()))
                    .withJar(new ServerManifest.Jar(installed.jarFile(),
                            plan.artifact().checksum() == null ? "none"
                                    : plan.artifact().checksum().algorithm().id(),
                            plan.artifact().checksum() == null ? ""
                                    : plan.artifact().checksum().value()));
            updated.write(entry.layout().manifestFile());
            return new Result(plan, updated, installed,
                    backup.map(result -> result.summary().archive()).orElse(null), point, stopped);
        } catch (ServerLoaderException e) {
            throw new ServerLoaderException("Обновление не завершилось: " + e.getMessage()
                    + "\nТочка отката сохранена: serverloader update " + entry.name() + " --rollback"
                    + (backup.isEmpty() ? "" : "\nБэкап мира: " + backup.get().summary().archive()), e);
        }
    }

    public RollbackResult rollback(ServerRegistry.Entry entry, boolean skipBackup, boolean allowStop,
                                   BackupService.Progress progress) {
        UpdateRollback.Point point = UpdateRollback.load(entry.layout()).orElseThrow(() ->
                new ServerLoaderException("Точки отката нет: " + entry.layout().dir()
                        .resolve(UpdateRollback.DIR)
                        + "\nОна создаётся только update <имя> --to <версия>"));
        boolean stopped = requireStopped(entry, allowStop);
        Optional<BackupService.CreateResult> backup = backup(entry, skipBackup, progress);
        UpdateRollback.restore(entry.layout());
        return new RollbackResult(point, backup.map(result -> result.summary().archive()).orElse(null),
                stopped);
    }

    /** Путь кэша, который возьмёт {@link io.serverloader.net.Downloader}: для «уже в кэше» в плане. */
    public Path cachedArtifact(CoreArtifact artifact) {
        String name = Path.of(artifact.fileName()).getFileName().toString()
                .replaceAll("[^A-Za-z0-9._-]", "_");
        String cached = artifact.checksum() == null
                ? "unverified-" + Integer.toHexString(artifact.url().hashCode()) + "-" + name
                : artifact.checksum().algorithm().id() + "-" + artifact.checksum().value() + "-" + name;
        return home.cacheDir().resolve("servers").resolve(cached);
    }

    public JavaResolver.Choice javaFor(Plan plan) {
        return javaResolver.resolve("auto", plan.artifact().javaMajor());
    }
}

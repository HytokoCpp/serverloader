package io.serverloader.cli;

import io.serverloader.backup.BackupService;
import io.serverloader.javaenv.JavaResolver;
import io.serverloader.meta.CoreProvider;
import io.serverloader.server.ServerInstaller;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import io.serverloader.server.UpdateRollback;
import io.serverloader.server.UpdateService;
import io.serverloader.util.Text;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code update}: меняет только jar ядра и server.json; мир, конфиги и плагины не трогает. */
@Command(name = "update", description = "Обновить jar ядра до последнего билда/загрузчика или другой версии")
public final class UpdateCommand extends BaseCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
    private String name;

    @Option(names = "--to", paramLabel = "<ver>", description = "Перейти на другую версию игры")
    private String to;

    @Option(names = "--build", paramLabel = "<N>",
            description = "Конкретный билд (Paper/Purpur) или загрузчик (Fabric)")
    private String build;

    @Option(names = "--dry-run", description = "Показать план и ничего не менять")
    private boolean dryRun;

    @Option(names = "--no-backup", description = "Не делать бэкап мира (риск несовместимости)")
    private boolean noBackup;

    @Option(names = "--stop", description = "Остановить запущенный сервер и продолжить")
    private boolean stop;

    @Option(names = "--rollback", description = "Вернуть jar и поля server.json из точки отката")
    private boolean rollback;

    @Override
    public Integer call() {
        ServerRegistry.Entry entry = requireManagedServer(name);
        ServerManifest manifest = entry.manifest();
        if (manifest.isAdopted()) {
            throw new ServerLoaderException("Сервер " + name + " принят через adopt: update не меняет"
                    + " чужой jar ядра. Обновление ядра — вручную в " + entry.layout().dir());
        }
        if (rollback) {
            return rollback(entry, manifest);
        }
        if (to != null || dryRun) {
            return plannedUpdate(entry, manifest);
        }
        return latestBuildUpdate(entry, manifest);
    }

    private Integer rollback(ServerRegistry.Entry entry, ServerManifest manifest) {
        if (to != null || build != null || dryRun) {
            throw new ServerLoaderException("--rollback не сочетается с --to, --build и --dry-run");
        }
        UpdateService service = new UpdateService(home(), services().installer(),
                services().javaResolver());
        UpdateService.RollbackResult result = service.rollback(entry, noBackup, stop,
                BackupCommand.progress());
        Console.line("");
        Console.ok("Сервер " + entry.name() + " откачен: " + result.point().core().id() + " "
                + result.point().core().version()
                + (result.point().core().build() == null ? "" : " build " + result.point().core().build()));
        Console.info("файл:    " + entry.layout().jarFile(result.point().jar().file()));
        Console.info("точка отката убрана");
        if (result.backup() == null) {
            Console.warn("Бэкап текущего состояния не делался (--no-backup)");
        } else {
            Console.info("бэкап:   " + result.backup());
        }
        Console.line("");
        Console.line("Запуск: serverloader run " + entry.name());
        return 0;
    }

    private Integer plannedUpdate(ServerRegistry.Entry entry, ServerManifest manifest) {
        UpdateService service = new UpdateService(home(), services().installer(),
                services().javaResolver());
        CoreProvider provider = services().providers().get(manifest.core().id());
        UpdateService.Plan plan = service.plan(entry, provider, to, build);
        printPlan(entry, manifest, plan, service);
        warnContentPacks(entry.layout());
        if (plan.noChange()) {
            Console.line("");
            Console.ok("Сервер " + entry.name() + " уже на " + manifest.core().id() + " "
                    + plan.artifact().version() + " build " + plan.artifact().buildOrDash());
            return 0;
        }
        JavaResolver.Choice java = service.javaFor(plan);
        String profileJava = manifest.profile(null).java();
        if (!"auto".equalsIgnoreCase(profileJava)) {
            JavaResolver.Choice explicit = services().javaResolver()
                    .resolve(profileJava, plan.artifact().javaMajor());
            if (explicit.runtime().major() < plan.artifact().javaMajor()) {
                throw new ServerLoaderException("Профиль сервера указывает Java "
                        + explicit.runtime().major() + ", а новой версии нужна Java "
                        + plan.artifact().javaMajor() + ".\\nПоправьте профиль: serverloader profiles"
                        + " ... --java " + plan.artifact().javaMajor());
            }
        }
        Console.info("Java:    " + java.describe());
        if (dryRun) {
            Console.line("");
            Console.info("--dry-run: ничего не изменено");
            return 0;
        }
        if (noBackup) {
            Console.warn("--no-backup: мир не сохранён; при несовместимости вернуть его будет нельзя");
        }
        UpdateService.Result result = service.apply(plan, noBackup, stop, BackupCommand.progress());
        Console.line("");
        if (result.stopped()) {
            Console.info("Сервер был остановлен (--stop)");
        }
        Console.ok("Сервер " + entry.name() + " обновлён: " + manifest.core().version()
                + " → " + result.manifest().core().version()
                + (result.manifest().core().build() == null ? "" : " build " + result.manifest().core().build()));
        Console.info("файл:   " + entry.layout().jarFile(result.manifest().jarFile()));
        Console.info("откат:  serverloader update " + entry.name() + " --rollback");
        if (result.backup() == null) {
            Console.warn("Бэкап мира не делался (--no-backup)");
        } else {
            Console.info("бэкап:  " + result.backup());
        }
        Console.line("");
        Console.line("Запуск: serverloader run " + entry.name());
        return 0;
    }

    private Integer latestBuildUpdate(ServerRegistry.Entry entry, ServerManifest manifest) {
        boolean stopped = UpdateService.requireStopped(entry, stop);
        if (stopped) {
            Console.info("Сервер был остановлен (--stop)");
        }
        ServerInstaller installer = services().installer();
        ServerInstaller.Result result = installer.update(entry.layout(), manifest, build);

        if (!result.changed()) {
            Console.ok("Сервер " + name + " уже на последнем билде: " + manifest.core().id() + " "
                    + manifest.core().version() + " build " + manifest.core().buildOrDash());
        } else {
            Console.ok("Сервер " + name + " обновлён: " + manifest.core().buildOrDash()
                    + " → " + result.artifact().buildOrDash() + " (" + result.artifact().version() + ")");
            Console.info("файл: " + entry.layout().jarFile(result.manifest().jarFile()));
        }

        CoreProvider provider = services().providers().get(manifest.core().id());
        String newer = installer.newerVersionHint(provider, result.manifest());
        if (newer != null) {
            Console.line("");
            Console.warn("Доступна новая версия Minecraft: " + newer
                    + " (установлена " + result.manifest().core().version() + ")");
            Console.info("Перейти на новую версию: serverloader update " + name + " --to " + newer
                    + " (с бэкапом и точкой отката)");
        }
        return 0;
    }

    private void printPlan(ServerRegistry.Entry entry, ServerManifest manifest,
                            UpdateService.Plan plan, UpdateService service) {
        Console.line("");
        Console.line("План обновления " + entry.name() + ":");
        Console.info("сейчас:  " + manifest.core().id() + " " + manifest.core().version()
                + " build " + manifest.core().buildOrDash()
                + ", Java " + plan.currentJava());
        Console.info("будет:   " + plan.definition().id() + " " + plan.artifact().version()
                + " build " + plan.artifact().buildOrDash()
                + ", Java " + plan.artifact().javaMajor());
        Path cached = service.cachedArtifact(plan.artifact());
        if (Files.isRegularFile(cached)) {
            long size;
            try {
                size = Files.size(cached);
            } catch (java.io.IOException e) {
                size = -1;
            }
            Console.info("файл:    " + plan.artifact().fileName()
                    + (size >= 0 ? " (" + Text.bytes(size) + ")" : "") + ", уже в кэше");
        } else {
            long size = services().http().contentLength(plan.artifact().url()).orElse(-1);
            Console.info("файл:    " + plan.artifact().fileName()
                    + (size >= 0 ? " (" + Text.bytes(size) + ")" : " (размер неизвестен)"));
        }
        Console.info("шаги:    " + (stop ? "stop → " : "")
                + (noBackup ? "" : "backup create → ")
                + "точка отката → скачать и проверить → заменить "
                + plan.artifact().fileName());
    }

    private void warnContentPacks(io.serverloader.server.ServerLayout layout) {
        boolean plugins = Files.isDirectory(layout.dir().resolve("plugins"));
        boolean mods = Files.isDirectory(layout.dir().resolve("mods"));
        if (plugins || mods) {
            Console.warn("В папке есть " + (plugins ? "plugins" : "") + (plugins && mods ? " и " : "")
                    + (mods ? "mods" : "") + ": часть плагинов/модов может не поддержать новую версию");
        }
    }
}

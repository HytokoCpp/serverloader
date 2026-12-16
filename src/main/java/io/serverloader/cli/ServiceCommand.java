package io.serverloader.cli;

import io.serverloader.home.Config;
import io.serverloader.javaenv.JavaResolver;
import io.serverloader.run.ProcessControl;
import io.serverloader.server.Profile;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import io.serverloader.service.ServiceManager;
import io.serverloader.service.ServicePlatform;
import io.serverloader.service.ServiceSpec;
import io.serverloader.service.ServiceUnit;
import io.serverloader.service.ServiceUnits;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code service}: автозапуск сервера через systemd/launchd/schtasks. */
@Command(name = "service", description = "Автозапуск сервера (systemd, launchd, schtasks)",
        subcommands = {ServiceCommand.Install.class, ServiceCommand.Status.class,
                ServiceCommand.Uninstall.class, ServiceCommand.ListServices.class})
public final class ServiceCommand extends BaseCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        CommandLine.usage(this, System.out);
        return 0;
    }

    private static ServiceManager manager(BaseCommand command) {
        return new ServiceManager(command.home());
    }

    @Command(name = "install", description = "Поставить сервер на автозапуск")
    public static final class Install extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера")
        private String server;

        @Option(names = "--profile", paramLabel = "<profile>", description = "Профиль запуска")
        private String profileName;

        @Option(names = "--no-restart", description = "Не перезапускать после падения")
        private boolean noRestart;

        @Option(names = "--system", description = "Системный юнит (Linux, нужен root)")
        private boolean system;

        @Option(names = "--dry-run", description = "Показать юнит и пути, ничего не записывать")
        private boolean dryRun;

        @Option(names = "--stop", description = "Остановить запущенный сервер перед установкой")
        private boolean stop;

        @Option(names = "--bin", paramLabel = "<path>",
                description = "Путь к bin/serverloader (если дистрибутив не рядом)")
        private String bin;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(server);
            ServerManifest manifest = entry.manifest();
            Profile profile = manifest.profile(profileName);
            String effectiveProfile = profileName == null ? manifest.defaultProfile() : profileName;
            if (dryRun && ProcessControl.isRunning(entry.layout())) {
                Console.warn("Сервер запущен: реальная установка потребует --stop");
            }
            if (!dryRun && ProcessControl.isRunning(entry.layout())) {
                if (!stop) {
                    throw new ServerLoaderException("Сервер " + server + " запущен —"
                            + " остановите его перед установкой сервиса (serverloader stop "
                            + server + ") или добавьте --stop");
                }
                ProcessControl.StopResult result = ProcessControl.stop(entry.layout());
                if (result == ProcessControl.StopResult.FAILED) {
                    throw new ServerLoaderException("Не удалось остановить " + server
                            + " перед установкой сервиса");
                }
            }
            JavaResolver.Choice java = services().javaResolver()
                    .resolve(profile.java(), services().requiredJava(manifest));
            Path appHome = appHome(bin);
            ServiceSpec spec = new ServiceSpec(server, effectiveProfile, home().root(),
                    entry.layout().dir(), appHome, java.runtime().executable(),
                    Path.of(System.getProperty("user.home")),
                    !noRestart, profile.restartDelaySec(), system);
            ServiceManager manager = manager(this);
            ServiceManager.InstallResult result = manager.install(spec, dryRun);
            if (dryRun) {
                Console.line("Платформа: " + manager.platform().id()
                        + " (" + manager.platform().manager() + ")");
                Console.line("Файл:      " + result.unit().path());
                Console.line("");
                Console.line(result.unit().content());
                if (result.unit().taskName() != null) {
                    Console.line("Задача:    " + result.unit().taskName());
                }
                Console.line("Ничего не записано (--dry-run).");
                return 0;
            }
            Console.ok("Сервис установлен: " + server);
            Console.info("платформа: " + manager.platform().id()
                    + " (" + manager.platform().manager() + ")");
            Console.info("профиль:   " + effectiveProfile);
            Console.info("файл:      " + result.unit().path());
            if (result.unit().taskName() != null) {
                Console.info("задача:    " + result.unit().taskName());
            }
            Console.info("запущен:   " + (result.started() ? "да" : "нет, стартует при входе/загрузке"));
            result.warnings().forEach(Console::warn);
            Console.line("");
            Console.info("статус:    serverloader service status " + server);
            Console.info("убрать:    serverloader service uninstall " + server);
            return 0;
        }

        private Path appHome(String bin) {
            if (bin != null && !bin.isBlank()) {
                Path launcher = Path.of(bin).toAbsolutePath().normalize();
                Path parent = launcher.getParent();
                return parent == null ? launcher : parent.getParent();
            }
            Path detected = ServiceUnits.appHome();
            if (detected == null) {
                throw new ServerLoaderException("Не удалось найти дистрибутив ServerLoader."
                        + "\nЗапустите из build/install/ServerLoader или укажите"
                        + " --bin /путь/к/bin/serverloader");
            }
            return detected;
        }
    }

    @Command(name = "status", description = "Состояние сервиса")
    public static final class Status extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера")
        private String server;

        @Override
        public Integer call() {
            ServiceManager manager = manager(this);
            ServiceManager.Status status = manager.status(server);
            if (!status.recorded()) {
                Console.line("Сервис " + server + " не установлен.");
                Console.info("Поставить: serverloader service install " + server);
                return 0;
            }
            Config.Service record = manager.config().service(server).orElse(null);
            Console.line("Сервис " + server + ": установлен ("
                    + status.platform().id() + " / " + status.platform().manager() + ")");
            if (record != null) {
                Console.info("профиль:        " + record.profile());
                Console.info("файл:           " + record.unitPath());
            }
            String state;
            if (status.running() != null && status.running()) {
                state = "работает";
            } else if (status.loaded() != null && status.loaded()) {
                state = "загружен, сервер не работает";
            } else {
                state = "не запущен";
            }
            Console.info("состояние:      " + state);
            if (status.restarts() != null) {
                Console.info("перезапусков:   " + status.restarts());
            }
            if (status.lastExit() != null) {
                Console.info("последний выход: " + status.lastExit());
            }
            Console.info("детали:         " + status.detail());
            if (!status.unitFileExists()) {
                Console.warn("файла юнита нет: " + (record == null ? "?" : record.unitPath()));
            }
            return 0;
        }
    }

    @Command(name = "uninstall", description = "Остановить и удалить сервис")
    public static final class Uninstall extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера")
        private String server;

        @Override
        public Integer call() {
            ServiceManager manager = manager(this);
            ServiceManager.UninstallResult result = manager.uninstall(server);
            Console.ok("Сервис снят: " + server);
            Console.info("файл удалён:      " + result.removed());
            Console.info("сервер остановлен: " + (result.serverStopped() ? "да" : "уже стоял"));
            result.warnings().forEach(Console::warn);
            Console.info("проверить: serverloader service list");
            return 0;
        }
    }

    @Command(name = "list", description = "Все установленные сервисы")
    public static final class ListServices extends BaseCommand implements Callable<Integer> {

        @Override
        public Integer call() {
            ServiceManager manager = manager(this);
            ServicePlatform platform = manager.platform();
            if (!platform.supported()) {
                Console.line("Автозапуск не поддерживается на этой системе ("
                        + System.getProperty("os.name", "?") + ").");
                return 0;
            }
            List<ServiceManager.Status> statuses = manager.statusAll();
            if (statuses.isEmpty()) {
                Console.line("Сервисов нет. Поставить: serverloader service install <сервер>");
                return 0;
            }
            List<String> headers = List.of("ИМЯ", "ПРОФИЛЬ", "ПЛАТФОРМА", "СОСТОЯНИЕ");
            List<List<String>> rows = new ArrayList<>();
            for (ServiceManager.Status status : statuses) {
                String state;
                if (status.running() != null && status.running()) {
                    state = "работает";
                } else if (status.loaded() != null && status.loaded()) {
                    state = "загружен, стоит";
                } else {
                    state = "не запущен";
                }
                if (!status.unitFileExists()) {
                    state = "файл юнита пропал";
                }
                rows.add(List.of(status.name(),
                        manager.config().service(status.name())
                                .map(Config.Service::profile).orElse("-"),
                        status.platform().id(), state));
            }
            Console.table(headers, rows);
            Console.line("");
            Console.line("Файлы: service status <имя>; убрать: service uninstall <имя>");
            return 0;
        }
    }
}

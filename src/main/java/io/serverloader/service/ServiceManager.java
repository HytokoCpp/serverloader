package io.serverloader.service;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.Config;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.run.ProcessControl;
import io.serverloader.server.ServerLayout;
import io.serverloader.util.AtomicFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Установка, снятие и опрос сервисов автозапуска. Никакого sudo: только пользовательские юниты. */
public final class ServiceManager {

    public record InstallResult(ServiceUnit unit, Config config, boolean started,
                                List<String> warnings) {
    }

    public record UninstallResult(Path removed, boolean serverStopped, List<String> warnings) {
    }

    public record Status(String name, ServicePlatform platform, boolean recorded,
                         boolean unitFileExists, Boolean loaded, Boolean running,
                         Integer restarts, Integer lastExit, String detail) {
    }

    private final ServerLoaderHome home;
    private final CommandRunner runner;
    private final ServicePlatform platform;

    public ServiceManager(ServerLoaderHome home) {
        this(home, new CommandRunner.Real(), ServicePlatform.detect());
    }

    public ServiceManager(ServerLoaderHome home, CommandRunner runner, ServicePlatform platform) {
        this.home = home;
        this.runner = runner;
        this.platform = platform;
    }

    public ServicePlatform platform() {
        return platform;
    }

    public Config config() {
        return home.config();
    }

    public ServiceUnit unit(ServiceSpec spec) {
        return ServiceUnits.forPlatform(platform, spec);
    }

    public InstallResult install(ServiceSpec spec, boolean dryRun) {
        if (!platform.supported()) {
            throw new ServerLoaderException("Автозапуск не поддерживается на этой системе ("
                    + System.getProperty("os.name", "?") + ").\n"
                    + "Поддерживаются Linux (systemd), macOS (launchd) и Windows (schtasks).");
        }
        if (platform == ServicePlatform.MACOS && spec.system()) {
            throw new ServerLoaderException("На macOS системные LaunchDaemons не поддерживаются:"
                    + " используйте пользовательский агент без --system");
        }
        if (platform == ServicePlatform.LINUX && spec.system() && !isRoot()) {
            throw new ServerLoaderException("--system требует root: юнит в /etc/systemd/system"
                    + " нельзя писать от пользователя.\nsudo утилита сама не вызывает —"
                    + " запустите установку от root либо уберите --system");
        }
        ServiceUnit unit = unit(spec);
        if (dryRun) {
            return new InstallResult(unit, null, false, List.of());
        }
        requireLauncher(spec);
        Config current = config();
        if (current.service(spec.serverName()).isPresent()) {
            throw new ServerLoaderException("Сервис " + spec.serverName()
                    + " уже установлен. Сначала: serverloader service uninstall "
                    + spec.serverName());
        }
        if (Files.exists(unit.path())) {
            throw new ServerLoaderException("Файл сервиса уже существует: " + unit.path()
                    + "\nОн не записан в config.json; уберите его вручную или переустановите"
                    + " через serverloader service uninstall " + spec.serverName());
        }

        List<String> warnings = new ArrayList<>();
        if (platform == ServicePlatform.WINDOWS && spec.system()) {
            warnings.add("--system на Windows создаёт задачу ONSTART: нужны права администратора,"
                    + " сервер стартует до входа пользователя");
        }
        write(unit);
        boolean started;
        try {
            started = activate(unit, spec, warnings);
        } catch (RuntimeException e) {
            rollback(unit, spec);
            throw e;
        }
        Config.Service record = new Config.Service(spec.serverName(), spec.profile(),
                platform.id(), unit.path().toString(), spec.serverDir().toString(),
                spec.restart(), spec.system(), Instant.now());
        Config updated = current.withService(record);
        try {
            home.saveConfig(updated);
        } catch (RuntimeException e) {
            rollback(unit, spec);
            throw e;
        }
        return new InstallResult(unit, updated, started, warnings);
    }

    public UninstallResult uninstall(String name) {
        Config config = config();
        Config.Service service = config.service(name).orElseThrow(() ->
                new ServerLoaderException("Сервис " + name + " не установлен"
                        + " (в config.json записи нет).\nЧто установлено: serverloader service list"));
        if (!platform.id().equals(service.platform())) {
            throw new ServerLoaderException("Сервис " + name + " установлен на другой ОС ("
                    + service.platform() + "), здесь его можно только удалить вручную: "
                    + service.unitPath());
        }
        List<String> warnings = new ArrayList<>();
        deactivate(name, service, warnings);

        Path layoutDir = service.serverDir() == null
                ? home.serversDir().resolve(name) : Path.of(service.serverDir());
        boolean stopped = false;
        if (ProcessControl.isRunning(ServerLayout.of(layoutDir))) {
            ProcessControl.StopResult result = ProcessControl.stop(ServerLayout.of(layoutDir));
            stopped = true;
            if (result == ProcessControl.StopResult.FAILED) {
                warnings.add("сервер не удалось остановить автоматически: проверьте процессы");
            } else if (result == ProcessControl.StopResult.FORCED) {
                warnings.add("сервер пришлось завершить принудительно");
            }
        }

        Path removed = Path.of(service.unitPath());
        delete(removed);
        if (platform == ServicePlatform.LINUX) {
            CommandRunner.Result reload = run(systemctl(service.system(), "daemon-reload"));
            if (!reload.ok()) {
                warnings.add("daemon-reload не удался: " + firstLine(reload.output()));
            }
        }
        Config updated = config.withoutService(name);
        home.saveConfig(updated);

        if (platform == ServicePlatform.MACOS && launchdStillLoaded(name)) {
            warnings.add("агент всё ещё загружен в launchd: проверьте launchctl print");
        }
        if (platform == ServicePlatform.WINDOWS) {
            CommandRunner.Result query = run(List.of("schtasks", "/Query", "/TN", taskName(name)));
            if (query.ok()) {
                warnings.add("задача всё ещё видна в schtasks: " + taskName(name));
            }
        }
        return new UninstallResult(removed, stopped, warnings);
    }

    public Status status(String name) {
        Config.Service service = config().service(name).orElse(null);
        if (service == null) {
            return new Status(name, platform, false, false, null, null, null, null,
                    "не установлен");
        }
        ServicePlatform recordedPlatform = ServicePlatform.fromId(service.platform());
        if (recordedPlatform != platform) {
            return new Status(name, recordedPlatform, true,
                    service.unitPath() != null && Files.isRegularFile(Path.of(service.unitPath())),
                    null, null, null, null, "запись с " + service.platform()
                    + ", на этой ОС не опросить");
        }
        return switch (platform) {
            case LINUX -> linuxStatus(service);
            case MACOS -> macosStatus(service);
            case WINDOWS -> windowsStatus(service);
            default -> new Status(name, platform, true, false, null, null, null, null,
                    "платформа не поддерживается");
        };
    }

    public List<Status> statusAll() {
        return config().services().values().stream()
                .sorted(Comparator.comparing(Config.Service::name))
                .map(service -> status(service.name()))
                .toList();
    }

    public List<Config.Service> installed() {
        return List.copyOf(config().services().values());
    }

    private Status linuxStatus(Config.Service service) {
        String unit = unitName(service);
        CommandRunner.Result result = run(systemctl(service.system(), "show", unit, "--no-pager",
                "--property=LoadState,ActiveState,SubState,NRestarts,ExecMainStatus,UnitFileState"));
        java.util.Map<String, String> values = parseKeyValues(result.output());
        boolean file = service.unitPath() != null && Files.isRegularFile(Path.of(service.unitPath()));
        if (!result.ok() && values.isEmpty()) {
            return new Status(service.name(), platform, true, file, false, false, null, null,
                    "systemctl недоступен: " + firstLine(result.output()));
        }
        boolean loaded = !"not-found".equals(values.get("LoadState"));
        boolean running = "active".equals(values.get("ActiveState"));
        Integer restarts = parseInteger(values.get("NRestarts"));
        Integer lastExit = parseInteger(values.get("ExecMainStatus"));
        String detail = "LoadState=" + value(values, "LoadState")
                + ", ActiveState=" + value(values, "ActiveState")
                + (values.containsKey("SubState") ? " (" + values.get("SubState") + ")" : "");
        return new Status(service.name(), platform, true, file, loaded, running, restarts,
                lastExit, detail);
    }

    private Status macosStatus(Config.Service service) {
        String label = launchdLabel(service.name());
        CommandRunner.Result result = run(List.of("launchctl", "print",
                "gui/" + uid() + "/" + label));
        if (!result.ok()) {
            return new Status(service.name(), platform, true,
                    service.unitPath() != null && Files.isRegularFile(Path.of(service.unitPath())),
                    false, false, null, null, "агент не загружен");
        }
        String state = match(result.output(), "state = (\\S+)");
        Integer runs = parseInteger(match(result.output(), "runs = (\\d+)"));
        Integer lastExit = parseInteger(match(result.output(), "last exit code = (-?\\d+)"));
        boolean running = "running".equals(state)
                || result.output().contains("pid =");
        Integer restarts = runs == null ? null : Math.max(0, runs - 1);
        String detail = "launchd state=" + (state == null ? "?" : state)
                + (runs == null ? "" : ", runs=" + runs)
                + (lastExit == null ? "" : ", последний выход=" + lastExit);
        return new Status(service.name(), platform, true,
                service.unitPath() != null && Files.isRegularFile(Path.of(service.unitPath())),
                true, running, restarts, lastExit, detail);
    }

    private Status windowsStatus(Config.Service service) {
        String task = taskName(service.name());
        CommandRunner.Result result = run(List.of("schtasks", "/Query", "/TN", task,
                "/FO", "LIST", "/V"));
        if (!result.ok()) {
            return new Status(service.name(), platform, true,
                    service.unitPath() != null && Files.isRegularFile(Path.of(service.unitPath())),
                    false, false, null, null, "задача не зарегистрирована");
        }
        String status = valueLine(result.output(), "Status");
        String lastRun = valueLine(result.output(), "Last Run Time");
        String lastResult = valueLine(result.output(), "Last Result");
        boolean running = status != null
                && (status.toLowerCase(Locale.ROOT).contains("running")
                || status.contains("Работает") || status.contains("Выполняется"));
        Integer lastExit = lastResult == null ? null : parseLastNumber(lastResult);
        String detail = "schtasks"
                + (status == null ? "" : " status=" + status)
                + (lastRun == null ? "" : ", последний запуск=" + lastRun)
                + (lastResult == null ? "" : ", последний результат=" + lastResult);
        return new Status(service.name(), platform, true,
                service.unitPath() != null && Files.isRegularFile(Path.of(service.unitPath())),
                true, running, null, lastExit, detail);
    }

    private boolean activate(ServiceUnit unit, ServiceSpec spec, List<String> warnings) {
        return switch (platform) {
            case LINUX -> {
                CommandRunner.Result reload = run(systemctl(spec.system(), "daemon-reload"));
                requireOk(reload, "systemctl daemon-reload");
                CommandRunner.Result enable = run(systemctl(spec.system(), "enable", "--now",
                        unit.path().getFileName().toString()));
                requireOk(enable, "systemctl enable --now");
                yield true;
            }
            case MACOS -> {
                CommandRunner.Result bootstrap = run(List.of("launchctl", "bootstrap",
                        "gui/" + uid(), unit.path().toString()));
                if (!bootstrap.ok()) {
                    CommandRunner.Result load = run(List.of("launchctl", "load", "-w",
                            unit.path().toString()));
                    requireOk(load, "launchctl bootstrap/load");
                }
                yield macStarted(unit, warnings);
            }
            case WINDOWS -> {
                String trigger = spec.system() ? "ONSTART" : "ONLOGON";
                CommandRunner.Result create = run(List.of("schtasks", "/Create", "/TN",
                        unit.taskName(), "/TR", "\"" + unit.path() + "\"", "/SC", trigger,
                        "/F"));
                requireOk(create, "schtasks /Create");
                CommandRunner.Result start = run(List.of("schtasks", "/Run", "/TN",
                        unit.taskName()));
                if (!start.ok()) {
                    warnings.add("задача создана, но не запустилась сейчас: "
                            + firstLine(start.output()) + " — старт при входе в систему");
                    yield false;
                }
                yield true;
            }
            default -> throw new ServerLoaderException("Платформа не поддерживается");
        };
    }

    /** launchd может принять агент, но не суметь его запустить (TCC, нет прав); ловим это. */
    private boolean macStarted(ServiceUnit unit, List<String> warnings) {
        try {
            Thread.sleep(1_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        }
        for (int i = 0; i < 10; i++) {
            CommandRunner.Result print = run(List.of("launchctl", "print",
                    "gui/" + uid() + "/" + unit.label()));
            if (!print.ok()) {
                warnings.add("launchctl принял агент, но job исчез: проверьте service status");
                return false;
            }
            String state = match(print.output(), "state = (\\S+)");
            Integer lastExit = parseInteger(match(print.output(), "last exit code = (-?\\d+)"));
            if ("running".equals(state) || print.output().contains("pid =")) {
                return true;
            }
            if (lastExit != null && lastExit != 0) {
                warnings.add("первый запуск агента завершился с кодом " + lastExit
                        + " — смотрите logs/service.log в папке сервера");
                return false;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return true;
            }
        }
        return true;
    }

    private void deactivate(String name, Config.Service service, List<String> warnings) {
        switch (platform) {
            case LINUX -> {
                CommandRunner.Result disable = run(systemctl(service.system(), "disable", "--now",
                        unitName(service)));
                if (!disable.ok()) {
                    warnings.add("systemctl disable --now: " + firstLine(disable.output()));
                }
            }
            case MACOS -> {
                CommandRunner.Result bootout = run(List.of("launchctl", "bootout",
                        "gui/" + uid() + "/" + launchdLabel(name)));
                if (!bootout.ok()) {
                    CommandRunner.Result unload = run(List.of("launchctl", "unload", "-w",
                            service.unitPath()));
                    if (!unload.ok()) {
                        warnings.add("launchctl bootout/unload: " + firstLine(bootout.output()));
                    }
                }
            }
            case WINDOWS -> {
                run(List.of("schtasks", "/End", "/TN", taskName(name)));
                CommandRunner.Result delete = run(List.of("schtasks", "/Delete", "/TN",
                        taskName(name), "/F"));
                if (!delete.ok()) {
                    warnings.add("schtasks /Delete: " + firstLine(delete.output()));
                }
            }
            default -> {
                return;
            }
        }
    }

    private void rollback(ServiceUnit unit, ServiceSpec spec) {
        try {
            switch (platform) {
                case LINUX -> run(systemctl(spec.system(), "disable", "--now",
                        unit.path().getFileName().toString()));
                case MACOS -> run(List.of("launchctl", "bootout",
                        "gui/" + uid() + "/" + unit.label()));
                case WINDOWS -> run(List.of("schtasks", "/Delete", "/TN", unit.taskName(), "/F"));
                default -> {
                }
            }
            delete(unit.path());
            if (unit.hasAux()) {
                delete(unit.auxPath());
            }
            if (platform == ServicePlatform.LINUX) {
                run(systemctl(spec.system(), "daemon-reload"));
            }
        } catch (RuntimeException ignored) {
            // исходная ошибка важнее ошибки уборки
        }
    }

    private void write(ServiceUnit unit) {
        try {
            Path parent = unit.path().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            AtomicFiles.writeString(unit.path(), unit.content());
            if (unit.hasAux()) {
                Path auxParent = unit.auxPath().getParent();
                if (auxParent != null) {
                    Files.createDirectories(auxParent);
                }
                AtomicFiles.writeString(unit.auxPath(), unit.auxContent());
            }
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать сервис " + unit.path() + ": "
                    + e.getMessage(), e);
        }
    }

    private void delete(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось удалить " + path + ": " + e.getMessage(), e);
        }
    }

    private void requireLauncher(ServiceSpec spec) {
        Path launcher = spec.appHome().resolve("bin").resolve(
                platform == ServicePlatform.WINDOWS ? "serverloader.bat" : "serverloader");
        if (!Files.isRegularFile(launcher)) {
            throw new ServerLoaderException("Не найден лаунчер " + launcher
                    + "\nСоберите дистрибутив: ./gradlew installDist, либо укажите --bin"
                    + " на существующий bin/serverloader");
        }
    }

    private boolean launchdStillLoaded(String name) {
        return run(List.of("launchctl", "print", "gui/" + uid() + "/" + launchdLabel(name))).ok();
    }

    private String launchdLabel(String name) {
        String safe = name.replaceAll("[^A-Za-z0-9_.-]", "_");
        return ServiceUnits.LAUNCHD_PREFIX + safe;
    }

    private String taskName(String name) {
        return ServiceUnits.WINDOWS_TASK_PREFIX + name;
    }

    private String unitName(Config.Service service) {
        return Path.of(service.unitPath()).getFileName().toString();
    }

    private List<String> systemctl(boolean systemUnit, String... args) {
        List<String> command = new ArrayList<>();
        command.add("systemctl");
        if (!systemUnit) {
            command.add("--user");
        }
        command.addAll(List.of(args));
        return command;
    }

    private boolean isRoot() {
        CommandRunner.Result result = run(List.of("id", "-u"));
        return result.ok() && "0".equals(result.output().trim());
    }

    private String uid() {
        CommandRunner.Result result = run(List.of("id", "-u"));
        return result.ok() ? result.output().trim() : "0";
    }

    private CommandRunner.Result run(List<String> command) {
        return runner.run(command);
    }

    private static void requireOk(CommandRunner.Result result, String what) {
        if (!result.ok()) {
            throw new ServerLoaderException(what + " не удался (код " + result.exitCode() + "): "
                    + firstLine(result.output()));
        }
    }

    private static String firstLine(String output) {
        if (output == null) {
            return "";
        }
        String trimmed = output.strip();
        int newline = trimmed.indexOf('\n');
        return newline < 0 ? trimmed : trimmed.substring(0, newline).strip();
    }

    private static java.util.Map<String, String> parseKeyValues(String output) {
        java.util.Map<String, String> values = new java.util.LinkedHashMap<>();
        if (output == null) {
            return values;
        }
        for (String line : output.split("\\R")) {
            int equals = line.indexOf('=');
            if (equals > 0) {
                values.put(line.substring(0, equals).trim(), line.substring(equals + 1).trim());
            }
        }
        return values;
    }

    private static String match(String output, String regex) {
        if (output == null) {
            return null;
        }
        var matcher = java.util.regex.Pattern.compile(regex).matcher(output);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String value(java.util.Map<String, String> values, String key) {
        return values.getOrDefault(key, "?");
    }

    private static Integer parseInteger(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseLastNumber(String value) {
        var matcher = java.util.regex.Pattern.compile("(-?\\d+)").matcher(value);
        String last = null;
        while (matcher.find()) {
            last = matcher.group(1);
        }
        return last == null ? null : parseInteger(last);
    }

    private static String valueLine(String output, String key) {
        if (output == null) {
            return null;
        }
        for (String line : output.split("\\R")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(key)) {
                return line.substring(colon + 1).trim();
            }
        }
        return null;
    }
}

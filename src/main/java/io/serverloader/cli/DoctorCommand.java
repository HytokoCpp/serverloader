package io.serverloader.cli;

import io.serverloader.home.Config;
import io.serverloader.javaenv.JavaResolver;
import io.serverloader.javaenv.JavaRuntime;
import io.serverloader.meta.JavaRequirement;
import io.serverloader.run.ProcessControl;
import io.serverloader.server.Eula;
import io.serverloader.server.RconService;
import io.serverloader.server.ServerProperties;
import io.serverloader.server.ServerRegistry;
import io.serverloader.service.ServiceManager;
import io.serverloader.service.ServicePlatform;
import io.serverloader.util.Text;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;

/** {@code doctor}: проверка окружения — Java, права, место, порты серверов, EULA и jar. */
@Command(name = "doctor", description = "Проверить окружение и найти проблемы")
public final class DoctorCommand extends BaseCommand implements Callable<Integer> {

    private static final long MIN_FREE_SPACE = 2L * 1024 * 1024 * 1024;

    @Override
    public Integer call() {
        List<List<String>> rows = new ArrayList<>();
        boolean broken = false;

        boolean writable = home().isWritable();
        rows.add(row("дом утилиты", writable ? "ok" : "проблема",
                home().root() + (writable ? "" : " — нет прав на запись")));
        broken |= !writable;

        long free = home().freeSpace();
        boolean spaceOk = free < 0 || free >= MIN_FREE_SPACE;
        rows.add(row("свободное место", spaceOk ? "ok" : "проблема",
                free < 0 ? "не удалось узнать" : Text.bytes(free)));
        broken |= !spaceOk;

        var installed = services().installedJavas().list();
        if (installed.isEmpty()) {
            rows.add(row("JDK в javas/", "внимание", "ни одного; serverloader java install "
                    + JavaRequirement.NEWEST_KNOWN));
        } else {
            rows.add(row("JDK в javas/", "ok", installed.stream()
                    .map(runtime -> Integer.toString(runtime.major()))
                    .reduce((left, right) -> left + ", " + right).orElse("")));
        }

        JavaRuntime.findOnPath().ifPresentOrElse(
                system -> rows.add(row("Java в PATH", "ok", system.display() + " — " + system.home())),
                () -> rows.add(row("Java в PATH", "внимание", "системной Java нет, будет использоваться javas/")));

        Integer defaultJava = services().config().defaultJava();
        rows.add(row("Java по умолчанию", "ok", defaultJava == null ? "auto" : defaultJava.toString()));

        java.util.Map<Integer, java.util.List<String>> portsInUse = new java.util.LinkedHashMap<>();
        for (ServerRegistry.Entry entry : services().registry().all()) {
            if (!entry.managed()) {
                rows.add(row("сервер " + entry.name(), "внимание", "не управляется утилитой (нет server.json)"));
                continue;
            }
            boolean jarPresent = Files.isRegularFile(entry.layout().jarFile(entry.manifest().jarFile()));
            boolean eulaOk = Eula.isAccepted(entry.layout().dir());
            rows.add(row("сервер " + entry.name(), jarPresent ? "ok" : "проблема",
                    (jarPresent ? entry.manifest().jarFile() : "нет jar — serverloader update " + entry.name())
                            + (eulaOk ? ", eula ok" : ", eula не принята")));
            broken |= !jarPresent;

            int port = ServerProperties.portOrDefault(entry.layout(),
                    entry.manifest().profile(null).port() == null ? 25565 : entry.manifest().profile(null).port());
            boolean running = ProcessControl.isRunning(entry.layout());
            boolean busy = portBusy(port);
            if (running) {
                RconService.Settings rcon = RconService.read(entry.layout(), entry.manifest());
                rows.add(row("RCON " + entry.name(), rcon.enabled() ? "ok" : "внимание",
                        rcon.enabled() ? "включён, порт " + rcon.port()
                                : "выключен — serverloader rcon enable " + entry.name() + " --stop"));
            }
            int requiredJava = services().requiredJava(entry.manifest());
            try {
                JavaResolver.Choice java = services().javaResolver()
                        .resolve(entry.manifest().profile(null).java(), requiredJava);
                rows.add(row("Java под " + entry.name(), "ok", java.describe()));
            } catch (ServerLoaderException e) {
                rows.add(row("Java под " + entry.name(), "проблема",
                        firstLine(e.getMessage())));
                broken = true;
            }
            portsInUse.computeIfAbsent(port, key -> new java.util.ArrayList<>()).add(entry.name());
            if (busy && !running) {
                rows.add(row("порт " + port + " (" + entry.name() + ")", "проблема", "занят другим процессом"));
                broken = true;
            } else {
                rows.add(row("порт " + port + " (" + entry.name() + ")", "ok",
                        running ? "занят этим сервером" : "свободен"));
            }
        }

        List<Config.Service> servicesInstalled = new ArrayList<>(
                services().config().services().values());
        if (!servicesInstalled.isEmpty()) {
            ServicePlatform platform = ServicePlatform.detect();
            if (!platform.supported()) {
                rows.add(row("сервисы автозапуска", "проблема",
                        "ОС не поддерживается, но в config.json есть " + servicesInstalled.size()
                                + " сервис(ов)"));
                broken = true;
            } else {
                ServiceManager manager = new ServiceManager(home());
                servicesInstalled.sort(java.util.Comparator.comparing(Config.Service::name));
                for (Config.Service service : servicesInstalled) {
                    ServiceManager.Status status = manager.status(service.name());
                    if (!status.unitFileExists()) {
                        rows.add(row("сервис " + service.name(), "проблема",
                                "файл юнита пропал: " + service.unitPath()));
                        broken = true;
                    } else if (status.loaded() != null && !status.loaded()) {
                        rows.add(row("сервис " + service.name(), "внимание",
                                "не загружен — " + status.detail()));
                    } else if (status.running() != null && !status.running()) {
                        rows.add(row("сервис " + service.name(), "внимание",
                                "загружен, сервер не работает"));
                    } else {
                        rows.add(row("сервис " + service.name(), "ok",
                                "работает, профиль " + service.profile()));
                    }
                }
            }
        }

        portsInUse.forEach((port, names) -> {
            if (names.size() > 1) {
                rows.add(row("порты серверов", "внимание",
                        "порт " + port + " указан у " + String.join(", ", names)
                                + " — одновременно они не запустятся"));
            }
        });

        Console.table(List.of("ПРОВЕРКА", "СТАТУС", "ДЕТАЛИ"), rows);
        Console.line("");
        if (broken) {
            Console.warn("Есть проблемы — см. строки со статусом 'проблема'");
            return 1;
        }
        Console.ok("Окружение в порядке");
        return 0;
    }

    private static List<String> row(String check, String status, String details) {
        return List.of(check, status, details == null ? "" : details);
    }

    private static String firstLine(String message) {
        if (message == null) {
            return "";
        }
        int newline = message.indexOf('\n');
        return newline < 0 ? message : message.substring(0, newline);
    }

    private static boolean portBusy(int port) {
        try (ServerSocket socket = new ServerSocket(port, 1, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort() != port;
        } catch (java.io.IOException e) {
            return true;
        }
    }
}

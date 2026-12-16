package io.serverloader.cli;

import io.serverloader.run.ProcessControl;
import io.serverloader.server.ServerProperties;
import io.serverloader.server.ServerRegistry;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Parameters;

/** {@code props <server>}: чтение и правка server.properties с сохранением комментариев. */
@Command(name = "props", description = "Читать и менять server.properties",
        subcommands = {PropsCommand.Get.class, PropsCommand.Set.class, PropsCommand.Unset.class})
public final class PropsCommand extends BaseCommand implements Callable<Integer> {

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");

    @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера или путь")
    private String server;

    @Override
    public Integer call() {
        CommandLine.usage(this, System.out);
        return 0;
    }

    private ServerRegistry.Entry entry() {
        return requireManagedServer(server);
    }

    @Command(name = "get", description = "Показать все ключи или один ключ")
    public static final class Get extends BaseCommand implements Callable<Integer> {

        @ParentCommand
        private PropsCommand parent;

        @Parameters(index = "0", arity = "0..1", paramLabel = "[key]", description = "Ключ")
        private String key;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = parent.entry();
            Map<String, String> entries = ServerProperties.entries(entry.layout().propertiesFile());
            if (key != null) {
                if (!entries.containsKey(key)) {
                    Console.problem("Ключ '" + key + "' не найден в server.properties");
                    return 1;
                }
                Console.line(entries.get(key));
                return 0;
            }
            if (entries.isEmpty()) {
                Console.line("server.properties пуст или ещё не создан: "
                        + entry.layout().propertiesFile());
                return 0;
            }
            Console.table(List.of("КЛЮЧ", "ЗНАЧЕНИЕ"), entries.entrySet().stream()
                    .map(item -> List.of(item.getKey(), item.getValue())).toList());
            return 0;
        }
    }

    @Command(name = "set", description = "Записать ключ (сервер должен быть остановлен)")
    public static final class Set extends BaseCommand implements Callable<Integer> {

        @ParentCommand
        private PropsCommand parent;

        @Parameters(index = "0", paramLabel = "<key>", description = "Ключ")
        private String key;

        @Parameters(index = "1", paramLabel = "<value>", description = "Новое значение")
        private String value;

        @Option(names = "--stop", description = "Остановить запущенный сервер, изменить и запустить снова")
        private boolean stop;

        @Option(names = "--profile", paramLabel = "<profile>", description = "Профиль для повторного запуска")
        private String profileName;

        @Option(names = "--java", paramLabel = "<major|path>", description = "Java для повторного запуска")
        private String java;

        @Override
        public Integer call() {
            checkKey(key);
            if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
                throw new ServerLoaderException("Значение не должно содержать перевод строки");
            }
            ServerRegistry.Entry entry = parent.entry();
            PropsCommand.edit(entry, services(), () -> {
                String old = ServerProperties.value(entry.layout().propertiesFile(), key);
                ServerProperties.update(entry.layout(), Map.of(key, value));
                Console.ok("Записано: " + key + "=" + value
                        + (old == null ? " (новый ключ)" : " (было: " + old + ")"));
            }, stop, profileName, java);
            return 0;
        }
    }

    @Command(name = "unset", description = "Удалить ключ (сервер должен быть остановлен)")
    public static final class Unset extends BaseCommand implements Callable<Integer> {

        @ParentCommand
        private PropsCommand parent;

        @Parameters(index = "0", paramLabel = "<key>", description = "Ключ")
        private String key;

        @Option(names = "--stop", description = "Остановить запущенный сервер, изменить и запустить снова")
        private boolean stop;

        @Option(names = "--profile", paramLabel = "<profile>", description = "Профиль для повторного запуска")
        private String profileName;

        @Option(names = "--java", paramLabel = "<major|path>", description = "Java для повторного запуска")
        private String java;

        @Override
        public Integer call() {
            checkKey(key);
            ServerRegistry.Entry entry = parent.entry();
            PropsCommand.edit(entry, services(), () -> {
                Map<String, String> entries =
                        ServerProperties.entries(entry.layout().propertiesFile());
                if (!entries.containsKey(key)) {
                    Console.info("Ключ '" + key + "' уже отсутствует");
                    return;
                }
                ServerProperties.remove(entry.layout(), Collections.singleton(key));
                Console.ok("Удалён ключ: " + key + " (было: " + entries.get(key) + ")");
            }, stop, profileName, java);
            return 0;
        }
    }

    private static void checkKey(String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new ServerLoaderException("Недопустимый ключ '" + key
                    + "': буквы, цифры, точка, дефис и подчёркивание");
        }
    }

    private static void edit(ServerRegistry.Entry entry, Services services, Runnable action,
                             boolean allowStop, String profileName, String java) {
        boolean running = ProcessControl.isRunning(entry.layout());
        if (running && !allowStop) {
            throw new ServerLoaderException("Сервер " + entry.name() + " запущен — остановите его:"
                    + " serverloader stop " + entry.name()
                    + " (или добавьте --stop: утилита остановит, изменит и запустит снова)");
        }
        ServerLaunch launch = running
                ? ServerLaunch.prepare(services, entry, profileName, java) : null;
        if (running) {
            Console.info("Останавливаю " + entry.name() + " перед правкой...");
            ProcessControl.StopResult result = ProcessControl.stop(entry.layout());
            if (result == ProcessControl.StopResult.FAILED) {
                throw new ServerLoaderException("Не удалось остановить сервер " + entry.name());
            }
            if (result == ProcessControl.StopResult.FORCED) {
                Console.warn("Сервер не остановился штатно — процесс снят принудительно");
            }
        }
        RuntimeException failure = null;
        try {
            action.run();
        } catch (RuntimeException e) {
            failure = e;
            throw e;
        } finally {
            if (launch != null) {
                try {
                    ServerLaunch.Started started = launch.start();
                    Console.ok("Сервер " + entry.name() + " снова запущен в фоне, pid "
                            + started.pid());
                    Console.info("лог: " + entry.layout().latestLog());
                } catch (RuntimeException e) {
                    if (failure != null) {
                        failure.addSuppressed(e);
                    } else {
                        throw new ServerLoaderException("Изменение записано, но сервер не удалось"
                                + " запустить: " + e.getMessage(), e);
                    }
                }
            }
        }
    }
}

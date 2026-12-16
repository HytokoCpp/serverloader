package io.serverloader.cli;

import io.serverloader.server.Memory;
import io.serverloader.server.Profile;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code profiles}: разные наборы памяти, Java и аргументов для одного сервера. */
@Command(name = "profiles", description = "Профили запуска сервера",
        subcommands = {
                ProfilesCommand.ProfilesList.class,
                ProfilesCommand.ProfilesAdd.class,
                ProfilesCommand.ProfilesSet.class,
                ProfilesCommand.ProfilesRemove.class,
                ProfilesCommand.ProfilesUse.class
        })
public final class ProfilesCommand implements Runnable {

    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    /** Общие опции add/set, чтобы профиль собирался одинаково. */
    static final class EditOptions {
        @Option(names = "--memory", paramLabel = "<2G|1G:2G>", description = "Память профиля")
        String memory;

        @Option(names = "--java", paramLabel = "<major|path|auto>", description = "Java профиля")
        String java;

        @Option(names = "--jvm-arg", description = "Дополнительный аргумент JVM (можно несколько)")
        List<String> jvmArgs = new ArrayList<>();

        @Option(names = "--server-arg", description = "Аргумент серверу (можно несколько)")
        List<String> serverArgs = new ArrayList<>();

        @Option(names = "--clear-args", description = "Сбросить все дополнительные аргументы профиля")
        boolean clearArgs;

        @Option(names = "--port", description = "Ожидаемый порт (для doctor)")
        Integer port;

        @Option(names = "--auto-restart", negatable = true, description = "Автоперезапуск после падения")
        Boolean autoRestart;

        @Option(names = "--restart-delay", paramLabel = "<sec>", description = "Задержка перед перезапуском")
        Integer restartDelay;

        Profile apply(Profile base) {
            Profile result = base;
            if (memory != null) {
                result = result.withMemory(Memory.parse(memory));
            }
            if (java != null) {
                result = result.withJava(java);
            }
            if (clearArgs) {
                result = result.withJvmArgs(List.of()).withServerArgs(List.of());
            }
            if (!jvmArgs.isEmpty()) {
                List<String> merged = new ArrayList<>(result.jvmArgs());
                merged.addAll(jvmArgs);
                result = result.withJvmArgs(merged);
            }
            if (!serverArgs.isEmpty()) {
                List<String> merged = new ArrayList<>(result.serverArgs());
                merged.addAll(serverArgs);
                result = result.withServerArgs(merged);
            }
            if (port != null) {
                result = result.withPort(port);
            }
            if (autoRestart != null) {
                result = result.withAutoRestart(autoRestart);
            }
            if (restartDelay != null) {
                result = result.withRestartDelay(restartDelay);
            }
            return result;
        }
    }

    @Command(name = "list", description = "Показать профили сервера")
    static final class ProfilesList extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
        String name;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(name);
            ServerManifest manifest = entry.manifest();
            List<String> headers = List.of("ПРОФИЛЬ", "ПО УМОЛЧАНИЮ", "ПАМЯТЬ", "JAVA", "JVM", "СЕРВЕР", "RESTART");
            List<List<String>> rows = new ArrayList<>();
            manifest.profiles().forEach((key, profile) -> rows.add(List.of(
                    key,
                    key.equals(manifest.defaultProfile()) ? "да" : "",
                    profile.memory().toString(),
                    profile.java(),
                    profile.jvmArgs().isEmpty() ? "-" : String.join(" ", profile.jvmArgs()),
                    profile.serverArgs().isEmpty() ? "-" : String.join(" ", profile.serverArgs()),
                    profile.autoRestart() ? "авто " + profile.restartDelaySec() + "s" : "-")));
            Console.table(headers, rows);
            return 0;
        }
    }

    @Command(name = "add", description = "Добавить профиль")
    static final class ProfilesAdd extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
        String name;

        @Parameters(index = "1", paramLabel = "<profile>", description = "Имя нового профиля")
        String profileName;

        @CommandLine.Mixin
        EditOptions options = new EditOptions();

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(name);
            ServerManifest manifest = entry.manifest();
            if (manifest.profiles().containsKey(profileName)) {
                throw new ServerLoaderException("Профиль '" + profileName + "' уже есть."
                        + " Изменить: serverloader profiles set " + name + " " + profileName);
            }
            Profile profile = options.apply(Profile.ofMemory(Memory.DEFAULT));
            ServerManifest updated = manifest.withProfile(profileName, profile);
            updated.write(entry.layout().manifestFile());
            Console.ok("Профиль '" + profileName + "' добавлен: память " + profile.memory()
                    + ", Java " + profile.java());
            return 0;
        }
    }

    @Command(name = "set", description = "Изменить профиль")
    static final class ProfilesSet extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
        String name;

        @Parameters(index = "1", paramLabel = "<profile>", description = "Имя профиля")
        String profileName;

        @CommandLine.Mixin
        EditOptions options = new EditOptions();

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(name);
            ServerManifest manifest = entry.manifest();
            Profile existing = manifest.profile(profileName);
            Profile updated = options.apply(existing);
            manifest.withProfile(profileName, updated).write(entry.layout().manifestFile());
            Console.ok("Профиль '" + profileName + "' обновлён: память " + updated.memory()
                    + ", Java " + updated.java()
                    + ", args " + updated.jvmArgs() + " / " + updated.serverArgs());
            return 0;
        }
    }

    @Command(name = "remove", description = "Удалить профиль")
    static final class ProfilesRemove extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
        String name;

        @Parameters(index = "1", paramLabel = "<profile>", description = "Имя профиля")
        String profileName;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(name);
            ServerManifest manifest = entry.manifest();
            if (manifest.profiles().size() <= 1) {
                throw new ServerLoaderException("Нельзя удалить последний профиль сервера");
            }
            manifest.withoutProfile(profileName).write(entry.layout().manifestFile());
            Console.ok("Профиль '" + profileName + "' удалён");
            return 0;
        }
    }

    @Command(name = "use", description = "Сделать профиль профилем по умолчанию")
    static final class ProfilesUse extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера")
        String name;

        @Parameters(index = "1", paramLabel = "<profile>", description = "Имя профиля")
        String profileName;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(name);
            entry.manifest().withDefaultProfile(profileName).write(entry.layout().manifestFile());
            Console.ok("Сервер " + name + " теперь запускается с профилем '" + profileName + "'");
            return 0;
        }
    }
}

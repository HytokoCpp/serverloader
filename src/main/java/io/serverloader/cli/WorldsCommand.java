package io.serverloader.cli;

import io.serverloader.backup.BackupManifest;
import io.serverloader.backup.BackupService;
import io.serverloader.run.ProcessControl;
import io.serverloader.server.ServerRegistry;
import io.serverloader.server.Worlds;
import io.serverloader.util.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Parameters;

/** {@code worlds <server>}: миры сервера, их размер, бэкап и удаление. */
@Command(name = "worlds", description = "Миры сервера: список, информация, бэкап и удаление",
        subcommands = {WorldsCommand.ListWorlds.class, WorldsCommand.Info.class,
                WorldsCommand.Backup.class, WorldsCommand.Delete.class})
public final class WorldsCommand extends BaseCommand implements Callable<Integer> {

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

    @Command(name = "list", description = "Показать миры, размер и участие в бэкапе")
    public static final class ListWorlds extends BaseCommand implements Callable<Integer> {

        @ParentCommand
        private WorldsCommand parent;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = parent.entry();
            List<Worlds.World> worlds = Worlds.list(entry);
            if (worlds.isEmpty()) {
                Console.line("Миров нет: запустите сервер один раз или проверьте level-name в"
                        + " server.properties");
                return 0;
            }
            List<List<String>> rows = new ArrayList<>();
            for (Worlds.World world : worlds) {
                rows.add(List.of(world.name(), type(world.type()), Text.bytes(world.bytes()),
                        Long.toString(world.files()), Text.timestamp(world.modified()) + " UTC",
                        world.inBackup() ? "да" : "нет"));
            }
            Console.table(List.of("МИР", "ТИП", "РАЗМЕР", "ФАЙЛОВ", "ИЗМЕНЁН", "В БЭКАПЕ"), rows);
            Console.line("");
            Console.info("level-name: " + Worlds.levelName(entry.layout()));
            return 0;
        }
    }

    @Command(name = "info", description = "Подробно про один мир")
    public static final class Info extends BaseCommand implements Callable<Integer> {

        @ParentCommand
        private WorldsCommand parent;

        @Parameters(index = "0", paramLabel = "<world>", description = "Имя мира")
        private String world;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = parent.entry();
            Worlds.World found = Worlds.find(entry, world);
            Console.line("Мир:      " + found.name());
            Console.info("тип:      " + type(found.type()));
            Console.info("папка:    " + found.dir());
            Console.info("размер:   " + Text.bytes(found.bytes()) + " в " + found.files() + " файлах");
            Console.info("изменён:  " + Text.timestamp(found.modified()) + " UTC");
            Console.info("в бэкапе: " + (found.inBackup() ? "да" : "нет (исключён фильтром)"));
            Console.info("level.dat: " + (java.nio.file.Files.isRegularFile(
                    found.dir().resolve("level.dat")) ? "есть" : "нет"));
            return 0;
        }
    }

    @Command(name = "backup", description = "Бэкап одного мира в отдельную папку")
    public static final class Backup extends BaseCommand implements Callable<Integer> {

        @ParentCommand
        private WorldsCommand parent;

        @Parameters(index = "0", paramLabel = "<world>", description = "Имя мира")
        private String world;

        @Option(names = "--keep", paramLabel = "<N>", defaultValue = "5",
                description = "Сколько последних бэкапов мира оставить (0 — не удалять)")
        private int keep;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = parent.entry();
            Worlds.World found = Worlds.find(entry, world);
            if (ProcessControl.isRunning(entry.layout())) {
                Console.warn("Сервер запущен: файлы мира могут меняться во время бэкапа");
            }
            BackupService service = new BackupService(home());
            BackupService.CreateResult result = service.createWorld(entry, found, keep,
                    BackupCommand.progress());
            BackupManifest manifest = result.summary().manifest();
            Console.line("");
            Console.ok("Бэкап мира " + found.name() + ": " + result.summary().archive());
            Console.info("файлов:  " + manifest.files() + ", данных: "
                    + Text.bytes(manifest.bytes()) + ", архив: "
                    + Text.bytes(result.summary().archiveBytes()));
            if (!result.pruned().isEmpty()) {
                Console.info("удалены старые: " + String.join(", ", result.pruned().stream()
                        .map(path -> path.getFileName().toString()).toList()));
            }
            return 0;
        }
    }

    @Command(name = "delete", description = "Удалить мир (только с --yes и при остановленном сервере)")
    public static final class Delete extends BaseCommand implements Callable<Integer> {

        @ParentCommand
        private WorldsCommand parent;

        @Parameters(index = "0", paramLabel = "<world>", description = "Имя мира")
        private String world;

        @Option(names = "--yes", description = "Подтвердить удаление без вопроса")
        private boolean yes;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = parent.entry();
            Worlds.World found = Worlds.find(entry, world);
            if (!yes) {
                throw new ServerLoaderException("Удаление мира " + found.name() + " ("
                        + Text.bytes(found.bytes()) + ", " + found.files() + " файлов) требует"
                        + " подтверждения: serverloader worlds " + entry.name() + " delete "
                        + found.name() + " --yes");
            }
            if (ProcessControl.isRunning(entry.layout())) {
                throw new ServerLoaderException("Сервер " + entry.name() + " запущен — остановите его:"
                        + " serverloader stop " + entry.name());
            }
            Worlds.delete(entry, found);
            Console.ok("Мир " + found.name() + " удалён (" + Text.bytes(found.bytes()) + ", "
                    + found.files() + " файлов)");
            return 0;
        }
    }

    private static String type(String type) {
        return switch (type) {
            case Worlds.TYPE_OVERWORLD -> "overworld";
            case Worlds.TYPE_NETHER -> "nether";
            case Worlds.TYPE_END -> "end";
            default -> "dimension";
        };
    }
}

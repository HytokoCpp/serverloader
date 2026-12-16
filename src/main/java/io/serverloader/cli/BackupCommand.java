package io.serverloader.cli;

import io.serverloader.backup.BackupManifest;
import io.serverloader.backup.BackupService;
import io.serverloader.server.ServerRegistry;
import io.serverloader.util.Text;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code backup}: архивы папки сервера и восстановление из них. */
@Command(name = "backup", description = "Бэкапы сервера: создать, показать, восстановить",
        subcommands = {BackupCommand.Create.class, BackupCommand.ListBackups.class, BackupCommand.Restore.class})
public final class BackupCommand extends BaseCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        CommandLine.usage(this, System.out);
        return 0;
    }

    @Command(name = "create", description = "Собрать бэкап: мир, конфиги, плагины, моды")
    public static final class Create extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера или путь к папке")
        private String name;

        @Option(names = "--keep", paramLabel = "<N>", defaultValue = "5",
                description = "Сколько последних архивов оставить (0 — не удалять старые)")
        private int keep;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(name);
            BackupService service = new BackupService(home());
            BackupService.CreateResult result = service.create(entry, keep, progress());
            BackupManifest manifest = result.summary().manifest();
            Console.line("");
            Console.ok("Бэкап " + entry.name() + ": " + result.summary().archive());
            Console.info("файлов:  " + manifest.files() + ", данных: " + Text.bytes(manifest.bytes())
                    + ", архив: " + Text.bytes(result.summary().archiveBytes()));
            Console.info("заняло:  " + elapsed(result.elapsed()));
            if (!result.pruned().isEmpty()) {
                Console.info("удалены старые: " + result.pruned().stream()
                        .map(path -> path.getFileName().toString())
                        .collect(Collectors.joining(", ")));
            }
            return 0;
        }
    }

    @Command(name = "list", description = "Показать бэкапы сервера")
    public static final class ListBackups extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера или путь к папке")
        private String name;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(name);
            List<BackupService.Summary> summaries = new BackupService(home()).list(entry.name());
            if (summaries.isEmpty()) {
                Console.line("Бэкапов нет. Собрать: serverloader backup create " + entry.name());
                return 0;
            }
            List<List<String>> rows = summaries.stream().map(summary -> {
                BackupManifest manifest = summary.manifest();
                return List.of(
                        summary.archive().getFileName().toString(),
                        manifest == null ? "-" : Text.timestamp(manifest.created()) + " UTC",
                        Text.bytes(summary.archiveBytes()),
                        manifest == null ? "-" : manifest.coreLine(),
                        manifest == null ? "-" : manifest.profileLine());
            }).toList();
            Console.table(List.of("ФАЙЛ", "СОЗДАН", "РАЗМЕР", "ЯДРО", "ПРОФИЛЬ"), rows);
            Console.line("");
            Console.line("Папка: " + new BackupService(home()).backupsDir(entry.name()));
            return 0;
        }
    }

    @Command(name = "restore", description = "Восстановить мир и конфиги из архива")
    public static final class Restore extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<name>", description = "Имя сервера или путь к папке")
        private String name;

        @Parameters(index = "1", paramLabel = "<file>", description = "Файл бэкапа (имя в папке бэкапов или путь)")
        private String file;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(name);
            BackupService service = new BackupService(home());
            Path archive = resolveArchive(service, entry, file);
            BackupService.RestoreResult result = service.restore(entry, archive, progress());
            Console.line("");
            Console.ok("Сервер " + entry.name() + " восстановлен из " + archive.getFileName());
            Console.info("файлов:  " + result.files() + ", данных: " + Text.bytes(result.bytes()));
            Console.info("ядро:    " + result.manifest().coreLine() + " (jar не менялся)");
            Console.info("состояние перед подменой: " + result.preRestore());
            Console.info("logs, cache, libraries, jar и server.json оставлены как были");
            return 0;
        }

        private Path resolveArchive(BackupService service, ServerRegistry.Entry entry, String file) {
            Path archive = Path.of(file);
            boolean bare = !archive.isAbsolute() && !file.contains("/") && !file.contains("\\");
            if (bare) {
                archive = service.backupsDir(entry.name()).resolve(file);
            }
            if (!Files.isRegularFile(archive)) {
                Path direct = Path.of(file);
                if (Files.isRegularFile(direct)) {
                    return direct;
                }
                List<BackupService.Summary> summaries = service.list(entry.name());
                String available = summaries.isEmpty() ? "бэкапов нет"
                        : summaries.stream()
                                .map(summary -> summary.archive().getFileName().toString())
                                .collect(Collectors.joining(", "));
                throw new ServerLoaderException("Бэкап '" + file + "' не найден."
                        + "\nЧто есть: " + available);
            }
            return archive;
        }
    }

    private static String elapsed(Duration duration) {
        long millis = duration.toMillis();
        if (millis < 1000) {
            return millis + "ms";
        }
        return String.format(Locale.ROOT, "%.1fs", millis / 1000.0);
    }

    static BackupService.Progress progress() {
        return new BackupService.Progress() {
            private long last = System.nanoTime();

            @Override
            public void onProgress(long copiedBytes, long totalBytes) {
                long now = System.nanoTime();
                if (now - last < 200_000_000L && copiedBytes < totalBytes) {
                    return;
                }
                last = now;
                int percent = totalBytes <= 0 ? 100
                        : (int) Math.min(100, copiedBytes * 100 / totalBytes);
                System.out.print("\r  прогресс: " + percent + "% (" + Text.bytes(copiedBytes)
                        + " / " + Text.bytes(totalBytes) + ")");
                System.out.flush();
                if (copiedBytes >= totalBytes) {
                    System.out.println();
                }
            }
        };
    }
}

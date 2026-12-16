package io.serverloader.cli;

import io.serverloader.content.ContentService;
import io.serverloader.content.Modrinth;
import io.serverloader.server.ServerRegistry;
import io.serverloader.util.Checksum;
import io.serverloader.util.Text;
import io.serverloader.util.Versions;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code plugins}: поиск, установка, список, удаление и обновление контента Modrinth. */
@Command(name = "plugins", description = "Плагины и моды из Modrinth",
        subcommands = {PluginsCommand.Search.class, PluginsCommand.Add.class, PluginsCommand.ListInstalled.class,
                PluginsCommand.Remove.class, PluginsCommand.Update.class})
public final class PluginsCommand extends BaseCommand implements Callable<Integer> {

    private static final List<String> LOADERS = List.of(
            "bukkit", "paper", "spigot", "purpur", "folia", "velocity", "bungeecord", "waterfall",
            "travertine", "fabric", "quilt", "forge", "neoforge");

    @Override
    public Integer call() {
        CommandLine.usage(this, System.out);
        return 0;
    }

    @Command(name = "search", description = "Найти плагин или мод в Modrinth")
    public static final class Search extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<query>", description = "Что искать")
        private String query;

        @Option(names = "--type", paramLabel = "<plugin|mod|datapack>",
                description = "Тип проекта (по умолчанию все)")
        private String type;

        @Option(names = "--limit", paramLabel = "<N>", defaultValue = "10",
                description = "Сколько результатов показать (1-100)")
        private int limit;

        @Override
        public Integer call() {
            String projectType = null;
            if (type != null && !type.isBlank()) {
                projectType = type.trim().toLowerCase(Locale.ROOT);
                if (!List.of("plugin", "mod", "datapack").contains(projectType)) {
                    throw new ServerLoaderException("--type: plugin, mod или datapack, получено: " + type);
                }
            }
            List<Modrinth.SearchHit> hits = services().modrinth()
                    .search(query, projectType, Math.max(1, Math.min(limit, 100)));
            if (hits.isEmpty()) {
                Console.line("Ничего не найдено по '" + query + "'");
                return 0;
            }
            List<List<String>> rows = new ArrayList<>();
            for (Modrinth.SearchHit hit : hits) {
                rows.add(List.of(
                        hit.title(),
                        hit.slug(),
                        Integer.toString(hit.downloads()),
                        gameVersions(hit.gameVersions()),
                        String.join(", ", loaders(hit.categories())),
                        serverSide(hit.serverSide())));
            }
            Console.table(List.of("ИМЯ", "SLUG", "ЗАГРУЗКИ", "ДО ВЕРСИИ", "ЗАГРУЗЧИКИ", "СЕРВЕР"), rows);
            Console.line("");
            Console.line("Установить: serverloader plugins add <сервер> <slug>");
            return 0;
        }

        private static String gameVersions(List<String> versions) {
            if (versions == null || versions.isEmpty()) {
                return "—";
            }
            String latest = versions.stream().max(Versions::compare).orElse(versions.get(0));
            return latest + " (" + versions.size() + ")";
        }

        private static List<String> loaders(List<String> categories) {
            if (categories == null) {
                return List.of();
            }
            return LOADERS.stream()
                    .filter(loader -> categories.stream().anyMatch(category -> category.equalsIgnoreCase(loader)))
                    .toList();
        }

        private static String serverSide(String value) {
            return switch (value == null ? "" : value) {
                case "required" -> "требуется";
                case "optional" -> "опционально";
                case "unsupported" -> "не поддерживается";
                default -> "—";
            };
        }
    }

    @Command(name = "add", description = "Поставить плагин или мод на сервер")
    public static final class Add extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера или путь к папке")
        private String server;

        @Parameters(index = "1", paramLabel = "<slug|url>", description = "Slug проекта Modrinth или ссылка")
        private String reference;

        @Option(names = "--version", paramLabel = "<V>",
                description = "Конкретная версия Modrinth (version_number или id)")
        private String version;

        @Option(names = "--game-version", paramLabel = "<X>",
                description = "Версия игры для выбора файла (по умолчанию версия ядра)")
        private String gameVersion;

        @Option(names = "--dry-run", description = "Показать, что будет установлено, и ничего не менять")
        private boolean dryRun;

        @Option(names = "--stop", description = "Остановить запущенный сервер и продолжить")
        private boolean stop;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(server);
            ContentService service = services().content();
            ContentService.AddPlan plan = service.planAdd(entry, reference, version, gameVersion);

            Console.line("");
            Console.line("Установка " + plan.project().title() + " на " + entry.name() + ":");
            Console.info("проект:  " + plan.project().title() + " (" + plan.project().slug()
                    + "), server_side=" + plan.project().serverSide());
            Console.info("версия:  " + plan.version().versionNumber()
                    + " (" + plan.version().versionType() + ")"
                    + (plan.gameVersion() == null ? "" : ", Minecraft " + plan.gameVersion()));
            Console.info("файл:    " + plan.filePath() + " (" + Text.bytes(plan.file().size()) + ")");
            Console.info("для:     " + String.join(", ", plan.target().loaders()));
            if (!"release".equals(plan.version().versionType())) {
                Console.warn("Это " + plan.version().versionType() + "-версия, не release");
            }
            if (plan.gameVersion() != null
                    && !plan.version().gameVersions().contains(plan.gameVersion())) {
                Console.warn("Версия не указывает поддержку Minecraft " + plan.gameVersion()
                        + ": " + String.join(", ", plan.version().gameVersions()));
            }
            dependencies(plan.version());
            if (dryRun) {
                Console.line("");
                Console.info("--dry-run: ничего не скачано и не записано");
                return 0;
            }
            ContentService.AddResult result = service.add(entry, plan, fetcher(), stop);
            Console.line("");
            Console.ok("Установлен " + plan.project().title() + " " + plan.version().versionNumber());
            Console.info("файл:    " + result.file());
            Console.info("sha512:  проверен");
            return 0;
        }

        private ContentService.Fetcher fetcher() {
            return file -> services().downloader().fetch(file.url(),
                    Checksum.sha512(file.sha512()), file.filename(),
                    home().cacheDir().resolve("content"));
        }

        private static void dependencies(Modrinth.Version version) {
            List<String> required = version.dependencies().stream()
                    .filter(dependency -> "required".equals(dependency.type()))
                    .map(dependency -> dependency.projectId() == null
                            ? dependency.versionId() : dependency.projectId())
                    .toList();
            if (!required.isEmpty()) {
                Console.warn("Зависимости Modrinth: " + String.join(", ", required)
                        + " — утилита их не скачивает, поставьте отдельно");
            }
        }
    }

    @Command(name = "list", description = "Что установлено на сервере")
    public static final class ListInstalled extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера или путь к папке")
        private String server;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(server);
            List<ContentService.Item> items = services().content().list(entry);
            if (items.isEmpty()) {
                Console.line("Контента нет. Найти: serverloader plugins search <query>");
                return 0;
            }
            List<List<String>> rows = new ArrayList<>();
            for (ContentService.Item item : items) {
                rows.add(List.of(
                        item.name(),
                        item.version(),
                        item.file(),
                        item.source(),
                        item.supported(),
                        item.exists() ? (item.managed() ? "управляется" : "вручную") : "файла нет"));
            }
            Console.table(List.of("ИМЯ", "ВЕРСИЯ", "ФАЙЛ", "ИСТОЧНИК", "ИГРА", "СОСТОЯНИЕ"), rows);
            Console.line("");
            Console.line("Обновить: serverloader plugins update " + entry.name());
            return 0;
        }
    }

    @Command(name = "remove", description = "Удалить плагин или мод")
    public static final class Remove extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера или путь к папке")
        private String server;

        @Parameters(index = "1", paramLabel = "<slug|file>", description = "Slug или файл")
        private String reference;

        @Option(names = "--stop", description = "Остановить запущенный сервер и продолжить")
        private boolean stop;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(server);
            ContentService.RemoveResult result = services().content().remove(entry, reference, stop);
            if (result.manual()) {
                Console.warn("Удалён файл, положенный вручную: " + result.file());
            } else {
                Console.ok("Удалён " + result.content().name() + " "
                        + result.content().version() + " (" + result.file().getFileName() + ")");
            }
            return 0;
        }
    }

    @Command(name = "update", description = "Обновить контент до новых версий Modrinth")
    public static final class Update extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера или путь к папке")
        private String server;

        @Parameters(index = "1", arity = "0..1", paramLabel = "[slug]",
                description = "Обновить только один проект")
        private String slug;

        @Option(names = "--dry-run", description = "Показать новые версии и ничего не менять")
        private boolean dryRun;

        @Option(names = "--stop", description = "Остановить запущенный сервер и продолжить")
        private boolean stop;

        private ContentService.Fetcher fetcher() {
            return file -> services().downloader().fetch(file.url(),
                    Checksum.sha512(file.sha512()), file.filename(),
                    home().cacheDir().resolve("content"));
        }

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(server);
            ContentService service = services().content();
            List<ContentService.UpdatePlan> plans = service.planUpdates(entry, slug);
            if (plans.isEmpty()) {
                Console.line("Управляемого контента нет. Установить: serverloader plugins add "
                        + entry.name() + " <slug>");
                return 0;
            }
            Console.line("");
            List<ContentService.UpdatePlan> changed = plans.stream()
                    .filter(ContentService.UpdatePlan::changed).toList();
            for (ContentService.UpdatePlan plan : plans) {
                if (plan.problem() != null) {
                    Console.warn(plan.current().name() + ": " + plan.problem());
                } else if (!plan.changed()) {
                    Console.info(plan.current().name() + ": уже последняя ("
                            + plan.current().version() + ")");
                } else {
                    Console.info(plan.current().name() + ": " + plan.current().version()
                            + " → " + plan.target().versionNumber()
                            + " (" + plan.filePath() + ")");
                }
            }
            if (changed.isEmpty()) {
                Console.line("");
                Console.ok("Обновлять нечего");
                return 0;
            }
            if (dryRun) {
                Console.line("");
                Console.info("--dry-run: ничего не скачано и не записано");
                return 0;
            }
            List<ContentService.UpdateResult> results = service.update(entry, plans, fetcher(), stop);
            Console.line("");
            int updated = 0;
            for (ContentService.UpdateResult result : results) {
                if (result.problem() != null || !result.plan().changed()) {
                    continue;
                }
                updated++;
                Console.ok("Обновлён " + result.content().name() + ": "
                        + result.plan().current().version() + " → " + result.content().version());
                Console.info("файл:    " + result.file());
                Console.info("старый:  " + (result.backup() == null ? "не было файла" : result.backup()));
            }
            Console.line("");
            Console.info("обновлено: " + updated);
            return 0;
        }
    }

}

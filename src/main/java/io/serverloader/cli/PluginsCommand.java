package io.serverloader.cli;

import io.serverloader.content.ContentService;
import io.serverloader.content.Hangar;
import io.serverloader.content.Modrinth;
import io.serverloader.server.ServerRegistry;
import io.serverloader.util.Text;
import io.serverloader.util.Versions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code plugins}: поиск, установка, список, удаление и обновление контента Modrinth и Hangar. */
@Command(name = "plugins", description = "Плагины и моды из Modrinth и Hangar",
        subcommands = {PluginsCommand.Search.class, PluginsCommand.Add.class,
                PluginsCommand.ListInstalled.class, PluginsCommand.Remove.class,
                PluginsCommand.Update.class})
public final class PluginsCommand extends BaseCommand implements Callable<Integer> {

    private static final List<String> LOADERS = List.of(
            "bukkit", "paper", "spigot", "purpur", "folia", "velocity", "bungeecord", "waterfall",
            "travertine", "fabric", "quilt", "forge", "neoforge");

    @Override
    public Integer call() {
        CommandLine.usage(this, System.out);
        return 0;
    }

    @Command(name = "search", description = "Найти плагин или мод в Modrinth и Hangar")
    public static final class Search extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<query>", description = "Что искать")
        private String query;

        @Option(names = "--type", paramLabel = "<plugin|mod|datapack>",
                description = "Тип проекта (по умолчанию все)")
        private String type;

        @Option(names = "--source", paramLabel = "<modrinth|hangar>",
                description = "Искать только в одном источнике")
        private String source;

        @Option(names = "--limit", paramLabel = "<N>", defaultValue = "10",
                description = "Сколько результатов показать (1-100)")
        private int limit;

        @Override
        public Integer call() {
            String projectType = null;
            if (type != null && !type.isBlank()) {
                projectType = type.trim().toLowerCase(Locale.ROOT);
                if (!List.of("plugin", "mod", "datapack").contains(projectType)) {
                    throw new ServerLoaderException("--type: plugin, mod или datapack, получено: "
                            + type);
                }
            }
            String only = source == null ? null : source.trim().toLowerCase(Locale.ROOT);
            if (only != null && !List.of("modrinth", "hangar").contains(only)) {
                throw new ServerLoaderException("--source: modrinth или hangar, получено: "
                        + source);
            }
            int wanted = Math.max(1, Math.min(limit, 100));
            List<Row> rows = new ArrayList<>();
            if (only == null || "modrinth".equals(only)) {
                for (Modrinth.SearchHit hit : services().modrinth()
                        .search(query, projectType, wanted)) {
                    rows.add(modrinthRow(hit));
                }
            }
            if ((only == null || "hangar".equals(only))
                    && (projectType == null || "plugin".equals(projectType))) {
                for (Hangar.Project project : services().hangar().search(query, wanted)) {
                    rows.add(hangarRow(project));
                }
            }
            if (rows.isEmpty()) {
                Console.line("Ничего не найдено по '" + query + "'"
                        + (only == null ? "" : " в " + only));
                return 0;
            }
            rows.sort(Comparator.comparingInt(Row::downloads).reversed());
            List<List<String>> table = new ArrayList<>();
            for (Row row : rows.subList(0, Math.min(wanted, rows.size()))) {
                table.add(List.of(row.source(), row.title(), row.slug(),
                        Integer.toString(row.downloads()), row.version(), row.platforms(),
                        row.server()));
            }
            Console.table(List.of("ИСТОЧНИК", "ИМЯ", "SLUG", "ЗАГРУЗКИ", "ДО ВЕРСИИ",
                    "ПЛАТФОРМЫ", "СЕРВЕР"), table);
            Console.line("");
            Console.line("Установить: serverloader plugins add <сервер> hangar:<slug>"
                    + " или <slug> (Modrinth)");
            return 0;
        }

        private static Row modrinthRow(Modrinth.SearchHit hit) {
            String version = hit.gameVersions() == null || hit.gameVersions().isEmpty()
                    ? "—" : hit.gameVersions().stream().max(Versions::compare).orElse("—");
            List<String> platforms = LOADERS.stream()
                    .filter(loader -> hit.categories() != null && hit.categories().stream()
                            .anyMatch(category -> category.equalsIgnoreCase(loader)))
                    .toList();
            return new Row("modrinth", hit.title(), hit.slug(), hit.downloads(), version,
                    platforms.isEmpty() ? "—" : String.join(", ", platforms),
                    serverSide(hit.serverSide()));
        }

        private static Row hangarRow(Hangar.Project project) {
            String version = project.platforms().values().stream()
                    .flatMap(List::stream)
                    .max(Versions::compare).orElse("—");
            return new Row("hangar", project.title(), project.slug(), project.downloads(),
                    version, String.join(", ", project.platforms().keySet()), "требуется");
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

    private record Row(String source, String title, String slug, int downloads, String version,
                       String platforms, String server) {
    }

    @Command(name = "add", description = "Поставить плагин или мод на сервер")
    public static final class Add extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера или путь к папке")
        private String server;

        @Parameters(index = "1", paramLabel = "<slug|url>",
                description = "Slug проекта, hangar:slug или ссылка")
        private String reference;

        @Option(names = "--source", paramLabel = "<modrinth|hangar>",
                description = "Источник (по умолчанию по ссылке или Modrinth)")
        private String source;

        @Option(names = "--version", paramLabel = "<V>",
                description = "Конкретная версия (Modrinth version_number/id, Hangar имя версии)")
        private String version;

        @Option(names = "--game-version", paramLabel = "<X>",
                description = "Версия игры для выбора файла (по умолчанию версия ядра)")
        private String gameVersion;

        @Option(names = "--no-deps", description = "Не ставить required-зависимости Modrinth")
        private boolean noDeps;

        @Option(names = "--dry-run", description = "Показать, что будет установлено, и ничего не менять")
        private boolean dryRun;

        @Option(names = "--stop", description = "Остановить запущенный сервер и продолжить")
        private boolean stop;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(server);
            ContentService service = services().content();
            ContentService.AddPlan plan = service.planAdd(entry, reference, source, version,
                    gameVersion, noDeps);

            Console.line("");
            Console.line("Установка " + plan.project().title() + " на " + entry.name() + ":");
            Console.info("источник: " + plan.project().label());
            Console.info("проект:   " + plan.project().title() + " (" + plan.project().slug()
                    + ")");
            Console.info("версия:   " + plan.version().versionNumber()
                    + " (" + plan.version().versionType() + ")"
                    + (plan.gameVersion() == null ? "" : ", Minecraft " + plan.gameVersion()));
            Console.info("файл:     " + plan.filePath() + " ("
                    + Text.bytes(plan.file().size()) + ", "
                    + plan.file().algorithm() + ")");
            Console.info("для:      " + (plan.version().platform() == null
                    ? String.join(", ", plan.target().loaders())
                    : plan.version().platform()));
            if (!"release".equals(plan.version().versionType())) {
                Console.warn("Это " + plan.version().versionType() + "-версия, не release");
            }
            if (plan.gameVersion() != null && !plan.version().gameVersions().isEmpty()
                    && !plan.version().gameVersions().contains(plan.gameVersion())) {
                Console.warn("Версия не указывает поддержку Minecraft " + plan.gameVersion()
                        + ": " + String.join(", ", plan.version().gameVersions()));
            }
            if (plan.dependencies().isEmpty()) {
                if (!noDeps) {
                    Console.info("зависимости: required нет");
                }
            } else {
                Console.info("зависимости: " + plan.dependencies().stream()
                        .map(dependency -> dependency.project().title() + " "
                                + dependency.versionNumber())
                        .collect(java.util.stream.Collectors.joining(", "))
                        + " — будут поставлены");
            }
            if (noDeps) {
                Console.info("--no-deps: required-зависимости не ставятся");
            }
            for (String note : plan.optional()) {
                Console.warn(note);
            }
            if (dryRun) {
                Console.line("");
                Console.info("--dry-run: ничего не скачано и не записано");
                return 0;
            }
            ContentService.AddResult result = service.add(entry, plan, fetcher(), stop);
            Console.line("");
            Console.ok("Установлен " + plan.project().title() + " "
                    + plan.version().versionNumber());
            Console.info("файл:    " + result.file());
            Console.info("хеш:     проверен (" + plan.file().algorithm() + ")");
            for (ContentService.Package dependency : plan.dependencies()) {
                Console.ok("Зависимость: " + dependency.project().title() + " "
                        + dependency.versionNumber());
                Console.info("файл:    " + entry.layout().dir().resolve(plan.target().folder()
                        + "/" + dependency.file().filename()));
            }
            return 0;
        }

        private ContentService.Fetcher fetcher() {
            return file -> services().downloader().fetch(file.url(), file.checksum(),
                    file.filename(), home().cacheDir().resolve("content"));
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

    @Command(name = "update", description = "Обновить контент Modrinth и Hangar")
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
            return file -> services().downloader().fetch(file.url(), file.checksum(),
                    file.filename(), home().cacheDir().resolve("content"));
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
                    Console.info(plan.current().name() + " ["
                            + plan.project().label() + "]: " + plan.current().version()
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
                Console.info("старый:  " + (result.backup() == null ? "не было файла"
                        : result.backup()));
            }
            Console.line("");
            Console.info("обновлено: " + updated);
            return 0;
        }
    }
}

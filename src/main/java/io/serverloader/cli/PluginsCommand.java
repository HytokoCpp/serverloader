package io.serverloader.cli;

import io.serverloader.content.ContentService;
import io.serverloader.content.Hangar;
import io.serverloader.content.Modrinth;
import io.serverloader.content.PluginConfigs;
import io.serverloader.content.PluginLocator;
import io.serverloader.content.PluginMetadata;
import io.serverloader.run.ProcessControl;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import io.serverloader.util.Text;
import io.serverloader.util.Versions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code plugins}: поиск, установка, список, удаление и обновление контента Modrinth и Hangar. */
@Command(name = "plugins", description = "Плагины и моды из Modrinth и Hangar",
        subcommands = {PluginsCommand.Search.class, PluginsCommand.Add.class,
                PluginsCommand.ListInstalled.class, PluginsCommand.Remove.class,
                PluginsCommand.Update.class, PluginsCommand.Info.class, PluginsCommand.Config.class})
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
                        kind(entry, item),
                        item.version(),
                        item.file(),
                        item.source(),
                        item.supported(),
                        item.exists() ? (item.managed() ? "управляется" : "вручную") : "файла нет"));
            }
            Console.table(List.of("ИМЯ", "ТИП", "ВЕРСИЯ", "ФАЙЛ", "ИСТОЧНИК", "ИГРА",
                    "СОСТОЯНИЕ"), rows);
            Console.line("");
            Console.line("Обновить: serverloader plugins update " + entry.name());
            return 0;
        }

        private static String kind(ServerRegistry.Entry entry, ContentService.Item item) {
            if (!item.exists()) {
                return "—";
            }
            Path file = entry.layout().dir().resolve(item.file());
            return PluginMetadata.readQuietly(file)
                    .map(metadata -> metadata.isMod() ? "мод" : "плагин")
                    .orElse("—");
        }
    }


    @Command(name = "info", description = "Метаданные плагина или мода из jar")
    public static final class Info extends BaseCommand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера или путь")
        private String server;

        @Parameters(index = "1", paramLabel = "<slug|file>", description = "Slug, имя или файл плагина")
        private String reference;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(server);
            PluginLocator.Located located = PluginLocator.locate(entry, reference);
            PluginMetadata metadata = located.metadata();
            Console.line((metadata.isMod() ? "Мод:     " : "Плагин:  ") + metadata.name());
            Console.info("тип:     " + (metadata.isMod() ? "мод" : "плагин"));
            Console.info("файл:    " + located.jar());
            Console.info("формат:  " + metadata.format());
            if (metadata.isMod() && metadata.id() != null
                    && !metadata.id().equalsIgnoreCase(metadata.name())) {
                Console.info("id:      " + metadata.id());
            }
            Console.info("версия:  " + metadata.version());
            Console.info("main:    " + (metadata.main() == null ? "—" : metadata.main()));
            Console.info("api:     " + (metadata.apiVersion() == null ? "—" : metadata.apiVersion()));
            if (metadata.isMod() && metadata.loader() != null) {
                Console.info("loader:  " + metadata.loader());
            } else if (metadata.bootstrapper() != null || metadata.loader() != null) {
                Console.info("paper:   bootstrapper=" + value(metadata.bootstrapper())
                        + ", loader=" + value(metadata.loader()));
            }
            Console.info("depend:  " + (metadata.depend().isEmpty() ? "—"
                    : String.join(", ", metadata.depend())));
            Console.info("softdepend: " + (metadata.softdepend().isEmpty() ? "—"
                    : String.join(", ", metadata.softdepend())));

            Set<String> installed = new LinkedHashSet<>();
            for (PluginMetadata plugin : PluginLocator.installed(entry)) {
                installed.add(plugin.name().toLowerCase(Locale.ROOT));
                if (plugin.id() != null) {
                    installed.add(plugin.id().toLowerCase(Locale.ROOT));
                }
            }
            List<String> missing = new ArrayList<>(metadata.depend().stream()
                    .filter(name -> !name.equalsIgnoreCase(metadata.name()))
                    .filter(name -> !PluginMetadata.platformDependency(name))
                    .filter(name -> !installed.contains(name.toLowerCase(Locale.ROOT)))
                    .toList());
            ServerManifest.Content hangarContent = hangarContent(entry, located, reference);
            if (hangarContent != null) {
                try {
                    Hangar.Version version = services().hangar()
                            .version(hangarContent.slug(), hangarContent.version());
                    String platform = hangarContent.platform() == null
                            ? targetPlatform(entry) : hangarContent.platform();
                    List<Hangar.Dependency> dependencies = version.dependencies().stream()
                            .filter(dependency -> dependency.platform() == null
                                    || dependency.platform().equalsIgnoreCase(platform))
                            .toList();
                    if (!dependencies.isEmpty()) {
                        Console.info("Hangar platformDependencies (" + platform + "):");
                        for (Hangar.Dependency dependency : dependencies) {
                            Console.info("  " + dependency.name()
                                    + (dependency.required() ? " — required" : " — optional"));
                            if (dependency.required()
                                    && !installed.contains(dependency.name().toLowerCase(Locale.ROOT))) {
                                missing.add(dependency.name());
                            }
                        }
                    }
                } catch (RuntimeException e) {
                    Console.warn("Hangar не отдал platformDependencies: " + firstLine(e));
                }
            }
            if (missing.isEmpty()) {
                Console.ok("Обязательные зависимости на месте");
            } else {
                Console.warn("Не установлены required-зависимости: "
                        + String.join(", ", new LinkedHashSet<>(missing)));
            }
            return 0;
        }

        private static ServerManifest.Content hangarContent(ServerRegistry.Entry entry,
                                                      PluginLocator.Located located,
                                                      String reference) {
            String file = located.jar().toAbsolutePath().normalize().toString();
            for (ServerManifest.Content content : entry.manifest().content()) {
                if (!content.hangar()) {
                    continue;
                }
                Path path = entry.layout().dir().resolve(content.file())
                        .toAbsolutePath().normalize();
                if (path.toString().equals(file)
                        || content.slug().equalsIgnoreCase(reference)
                        || content.name().equalsIgnoreCase(reference)) {
                    return content;
                }
            }
            return null;
        }

        private static String targetPlatform(ServerRegistry.Entry entry) {
            String core = entry.manifest().core() == null ? null : entry.manifest().core().id();
            return io.serverloader.content.ContentTarget.forCore(core)
                    .map(io.serverloader.content.ContentTarget::hangarPlatform)
                    .orElse("PAPER");
        }

        private static String firstLine(RuntimeException e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            int newline = message.indexOf('\n');
            return newline < 0 ? message : message.substring(0, newline);
        }

        private static String value(String text) {
            return text == null ? "—" : text;
        }
    }


    @Command(name = "config", description = "Конфиги плагина или мода: пути, ключи и точечная правка")
    public static final class Config extends BaseCommand implements Callable<Integer> {

        private static final Set<String> CONFIG_EXTENSIONS = Set.of(
                "yml", "yaml", "json", "toml", "conf", "properties", "ini", "cfg");

        @Parameters(index = "0", paramLabel = "<server>", description = "Имя сервера или путь")
        private String server;

        @Parameters(index = "1", paramLabel = "<slug>", description = "Slug, имя или файл плагина")
        private String reference;

        @Option(names = "--list", description = "Показать конфиги и их ключи верхнего уровня")
        private boolean list;

        @Option(names = "--get", paramLabel = "<key>", description = "Напечатать значение ключа")
        private String getKey;

        @Option(names = "--set", arity = "2", paramLabel = "<key> <value>",
                description = "Заменить скалярное значение ключа")
        private String[] set;

        @Option(names = "--dry-run", description = "Показать diff и ничего не менять")
        private boolean dryRun;

        @Option(names = "--stop", description = "Остановить запущенный сервер, изменить и запустить")
        private boolean stop;

        @Option(names = "--profile", paramLabel = "<profile>",
                description = "Профиль для повторного запуска")
        private String profileName;

        @Option(names = "--java", paramLabel = "<major|path>",
                description = "Java для повторного запуска")
        private String java;

        @Override
        public Integer call() {
            ServerRegistry.Entry entry = requireManagedServer(server);
            PluginLocator.Located located = PluginLocator.locate(entry, reference);
            int modes = (list ? 1 : 0) + (getKey != null ? 1 : 0) + (set != null ? 1 : 0);
            if (modes > 1) {
                throw new ServerLoaderException("Выберите один режим: --list, --get или --set");
            }
            if (set != null && set.length != 2) {
                throw new ServerLoaderException("--set требует ключ и значение: --set <key> <value>");
            }
            List<Path> configs = PluginConfigs.files(entry, located, reference);
            if (list) {
                list(entry, located, configs);
                return 0;
            }
            if (getKey != null) {
                if (configs.isEmpty()) {
                    throw new ServerLoaderException("У плагина нет поддерживаемых конфигов"
                            + " (yml, yaml, properties, json, toml): сначала запустите сервер один раз");
                }
                Console.line(getKey + " = " + PluginConfigs.getAny(configs, getKey));
                return 0;
            }
            if (set != null) {
                edit(entry, located, configs, set[0], set[1], dryRun, stop, profileName, java);
                return 0;
            }
            listPaths(entry, located);
            return 0;
        }

        private void list(ServerRegistry.Entry entry, PluginLocator.Located located,
                          List<Path> configs) {
            if (configs.isEmpty()) {
                Console.line("Поддерживаемых конфигов нет (yml, yaml, properties, json, toml)."
                        + " Ожидаемые пути:");
                for (Path dir : PluginConfigs.expectedDirs(entry, located, reference)) {
                    Console.line("  " + entry.layout().dir().relativize(dir.resolve("config.yml")));
                }
                return;
            }
            for (Path file : configs) {
                Console.line(entry.layout().dir().relativize(file).toString());
                List<String> keys = PluginConfigs.topLevelKeysAny(file);
                Console.info(keys.isEmpty() ? "  (пусто)" : "  ключи: " + String.join(", ", keys));
            }
        }

        private void edit(ServerRegistry.Entry entry, PluginLocator.Located located,
                          List<Path> configs, String key, String value, boolean dryRun,
                          boolean allowStop, String profileName, String java) {
            if (configs.isEmpty()) {
                throw new ServerLoaderException("У плагина нет поддерживаемых конфигов"
                        + " (yml, yaml, properties, json, toml): сначала запустите сервер один раз");
            }
            boolean running = ProcessControl.isRunning(entry.layout());
            if (running && !allowStop && !dryRun) {
                throw new ServerLoaderException("Сервер " + entry.name() + " запущен — остановите его:"
                        + " serverloader stop " + entry.name()
                        + " (или добавьте --stop: утилита остановит, изменит и запустит снова)");
            }
            PluginConfigs.Edit edit = PluginConfigs.editAny(configs, key, value);
            if (dryRun) {
                Console.line(edit.diff());
                Console.info("--dry-run: файл не изменён");
                return;
            }
            ServerLaunch launch = null;
            RuntimeException failure = null;
            if (running && allowStop) {
                launch = ServerLaunch.prepare(services(), entry, profileName, java);
                Console.info("Останавливаю " + entry.name() + " перед правкой...");
                ProcessControl.StopResult result = ProcessControl.stop(entry.layout());
                if (result == ProcessControl.StopResult.FAILED) {
                    throw new ServerLoaderException("Не удалось остановить сервер " + entry.name());
                }
                if (result == ProcessControl.StopResult.FORCED) {
                    Console.warn("Сервер не остановился штатно — процесс снят принудительно");
                }
            }
            try {
                Path backup = PluginConfigs.backup(entry.layout(), edit.file());
                PluginConfigs.write(edit);
                Console.ok("Изменено: " + entry.layout().dir().relativize(edit.file())
                        + ":" + edit.line() + " (" + edit.oldValue() + " → " + edit.newValue() + ")");
                Console.info("копия: " + entry.layout().dir().relativize(backup));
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

        private void listPaths(ServerRegistry.Entry entry, PluginLocator.Located located) {
            PluginMetadata metadata = located.metadata();
            Path root = entry.layout().dir();
            List<List<String>> existing = new ArrayList<>();
            Set<Path> expected = new LinkedHashSet<>();
            for (Path dir : PluginConfigs.expectedDirs(entry, located, reference)) {
                if (Files.isDirectory(dir)) {
                    try (Stream<Path> walk = Files.walk(dir, 2)) {
                        walk.filter(Files::isRegularFile)
                                .filter(file -> configFile(file.getFileName().toString()))
                                .sorted()
                                .forEach(file -> existing.add(List.of(
                                        root.relativize(file).toString(),
                                        Text.bytes(size(file)),
                                        Text.timestamp(modified(file)) + " UTC")));
                    } catch (IOException e) {
                        throw new ServerLoaderException("Не удалось прочитать " + dir + ": "
                                + e.getMessage(), e);
                    }
                } else {
                    Path config = dir.resolve("config.yml");
                    if (!Files.isRegularFile(config)) {
                        expected.add(config);
                    }
                }
            }
            Console.line((metadata.isMod() ? "Мод: " : "Плагин: ") + metadata.name()
                    + " (" + located.jar().getFileName() + ")");
            if (existing.isEmpty()) {
                Console.info("существующих конфигов не найдено");
            } else {
                Console.line("");
                Console.line("Существующие конфиги:");
                Console.table(List.of("ПУТЬ", "РАЗМЕР", "ИЗМЕНЁН"), existing);
            }
            if (!expected.isEmpty()) {
                Console.line("");
                Console.line("Ожидаемые пути (появятся после первого запуска плагина):");
                expected.forEach(path -> Console.line("  " + root.relativize(path)));
            }
            Console.info("Правка: --get <key>, --set <key> <value>, --list");
        }

        private static boolean configFile(String name) {
            int dot = name.lastIndexOf('.');
            return dot > 0 && CONFIG_EXTENSIONS.contains(
                    name.substring(dot + 1).toLowerCase(Locale.ROOT));
        }

        private static long size(Path file) {
            try {
                return Files.size(file);
            } catch (IOException e) {
                return 0;
            }
        }

        private static java.time.Instant modified(Path file) {
            try {
                return Files.getLastModifiedTime(file).toInstant();
            } catch (IOException e) {
                return null;
            }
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

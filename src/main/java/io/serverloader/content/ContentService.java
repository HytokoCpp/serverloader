package io.serverloader.content;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.run.ProcessControl;
import io.serverloader.server.ServerLayout;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import io.serverloader.util.AtomicFiles;
import io.serverloader.util.Text;
import io.serverloader.util.Versions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Установка, обновление и удаление контента Modrinth. Файлы кладутся только в {@code plugins/} или
 * {@code mods/} по семейству ядра; учёт ведётся в {@code server.json → content}. Старый файл при
 * обновлении уезжает в скрытую {@code .serverloader-plugin-backup/}.
 */
public final class ContentService {

    public static final String BACKUP_DIR = ".serverloader-plugin-backup";
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    public interface Fetcher {
        Path fetch(Modrinth.File file);
    }

    public record AddPlan(Modrinth.Project project, ContentTarget target, Modrinth.Version version,
                           Modrinth.File file, String gameVersion, String filePath) {
    }

    public record AddResult(AddPlan plan, Path file, ServerManifest.Content content) {
    }

    public record Item(String name, String version, String file, String source, String supported,
                        boolean managed, boolean exists) {
    }

    public record UpdatePlan(ServerManifest.Content current, Modrinth.Project project,
                             Modrinth.Version target, String filePath, String problem) {

        public boolean changed() {
            return problem == null && target != null
                    && !target.versionNumber().equals(current.version());
        }
    }

    public record UpdateResult(UpdatePlan plan, ServerManifest.Content content, Path backup,
                               Path file, String problem) {
    }

    public record RemoveResult(ServerManifest.Content content, Path file, boolean manual) {
    }

    private final ServerLoaderHome home;
    private final Modrinth modrinth;

    public ContentService(ServerLoaderHome home, Modrinth modrinth) {
        this.home = home;
        this.modrinth = modrinth;
    }

    public ContentTarget target(ServerRegistry.Entry entry) {
        ServerManifest manifest = manifest(entry);
        return ContentTarget.forCore(manifest.core() == null ? null : manifest.core().id())
                .orElseThrow(() -> new ServerLoaderException("Для ядра "
                        + (manifest.core() == null ? "?" : manifest.core().id())
                        + " автоматическая установка контента не поддерживается:"
                        + " гибриды, vanilla, standalone и неизвестные ядра требуют ручной папки."));
    }

    public AddPlan planAdd(ServerRegistry.Entry entry, String reference, String requestedVersion,
                           String explicitGameVersion) {
        ContentTarget target = target(entry);
        ServerManifest manifest = manifest(entry);
        String gameVersion = explicitGameVersion == null || explicitGameVersion.isBlank()
                ? (target.gameVersionRelevant() ? manifest.core().version() : null)
                : explicitGameVersion.trim();
        Modrinth.Project project = modrinth.project(projectId(reference));
        if (project.clientOnly()) {
            throw new ServerLoaderException("Проект " + project.title() + " — клиентский:"
                    + " client_side=required, server_side=unsupported. На сервер он не ставится.");
        }
        if ("unsupported".equals(project.serverSide())) {
            throw new ServerLoaderException("У проекта " + project.title()
                    + " server_side=unsupported: на сервере он не работает.");
        }
        Modrinth.Version version = chooseVersion(project, modrinth.versions(project.slug()),
                target, gameVersion, requestedVersion);
        Modrinth.File file = version.primaryFile();
        if (file == null || file.url() == null) {
            throw new ServerLoaderException("У версии " + version.versionNumber()
                    + " проекта " + project.title() + " нет файла для скачивания");
        }
        if (file.sha512() == null || file.sha512().isBlank()) {
            throw new ServerLoaderException("Modrinth не отдал sha512 для " + file.filename()
                    + "; установка без проверки запрещена");
        }
        String name = safeName(file.filename());
        String path = target.folder() + "/" + name;
        for (ServerManifest.Content item : manifest.content()) {
            if (item.slug() != null && item.slug().equalsIgnoreCase(project.slug())) {
                throw new ServerLoaderException("Контент " + project.slug() + " уже установлен как "
                        + item.file() + ". Обновить: serverloader plugins update "
                        + entry.name() + " " + project.slug());
            }
        }
        Path targetFile = entry.layout().dir().resolve(path);
        if (Files.exists(targetFile)) {
            throw new ServerLoaderException("Файл уже есть и не управляется утилитой: " + targetFile
                    + "\nУберите его или переименуйте, чтобы не перезаписать вручную положенный файл.");
        }
        return new AddPlan(project, target, version, file, gameVersion, path);
    }

    public AddResult add(ServerRegistry.Entry entry, AddPlan plan, Fetcher fetcher, boolean allowStop) {
        requireStopped(entry, allowStop);
        Path target = entry.layout().dir().resolve(plan.filePath());
        Path cached = fetcher.fetch(plan.file());
        try {
            Files.createDirectories(target.getParent());
            AtomicFiles.copy(cached, target);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось положить " + target + ": " + e.getMessage(), e);
        }
        ServerManifest manifest = ServerManifest.read(entry.layout().manifestFile());
        List<ServerManifest.Content> content = new ArrayList<>(manifest.content());
        ServerManifest.Content item = new ServerManifest.Content(
                plan.project().slug(), plan.project().id(), plan.project().title(),
                plan.version().versionNumber(), plan.version().gameVersions(),
                plan.version().loaders(), plan.filePath(), plan.file().sha512(), Instant.now());
        content.add(item);
        manifest.withContent(content).write(entry.layout().manifestFile());
        return new AddResult(plan, target, item);
    }

    public List<Item> list(ServerRegistry.Entry entry) {
        ContentTarget target = target(entry);
        ServerManifest manifest = manifest(entry);
        List<Item> items = new ArrayList<>();
        Set<String> managedFiles = new HashSet<>();
        for (ServerManifest.Content content : manifest.content()) {
            Path file = entry.layout().dir().resolve(content.file());
            managedFiles.add(normalize(content.file()));
            items.add(new Item(content.name(), content.version(), content.file(), "Modrinth",
                    supported(target, manifest, content), true, Files.isRegularFile(file)));
        }
        Path folder = entry.layout().dir().resolve(target.folder());
        if (Files.isDirectory(folder)) {
            try (Stream<Path> files = Files.list(folder)) {
                files.filter(Files::isRegularFile).forEach(file -> {
                    String relative = target.folder() + "/" + file.getFileName();
                    if (!managedFiles.contains(normalize(relative))) {
                        items.add(new Item(file.getFileName().toString(), "—", relative,
                                "вручную", "—", false, true));
                    }
                });
            } catch (IOException e) {
                throw new ServerLoaderException("Не удалось прочитать " + folder + ": "
                        + e.getMessage(), e);
            }
        }
        items.sort((left, right) -> {
            if (left.managed() != right.managed()) {
                return left.managed() ? -1 : 1;
            }
            return left.name().compareToIgnoreCase(right.name());
        });
        return items;
    }

    public List<UpdatePlan> planUpdates(ServerRegistry.Entry entry, String slug) {
        ContentTarget target = target(entry);
        ServerManifest manifest = manifest(entry);
        String gameVersion = target.gameVersionRelevant() ? manifest.core().version() : null;
        List<UpdatePlan> plans = new ArrayList<>();
        for (ServerManifest.Content content : manifest.content()) {
            if (slug != null && !slug.isBlank() && !slug.equalsIgnoreCase(content.slug())) {
                continue;
            }
            try {
                Modrinth.Project project = modrinth.project(content.slug());
                if (project.clientOnly() || "unsupported".equals(project.serverSide())) {
                    plans.add(new UpdatePlan(content, project, null, content.file(),
                            "проект больше не поддерживает сервер"));
                    continue;
                }
                Modrinth.Version version = chooseVersion(project, modrinth.versions(content.slug()),
                        target, gameVersion, null);
                Modrinth.File file = version.primaryFile();
                if (file == null) {
                    plans.add(new UpdatePlan(content, project, null, content.file(),
                            "у версии " + version.versionNumber() + " нет файла"));
                    continue;
                }
                plans.add(new UpdatePlan(content, project, version,
                        target.folder() + "/" + safeName(file.filename()), null));
            } catch (ServerLoaderException e) {
                plans.add(new UpdatePlan(content, null, null, content.file(), e.getMessage()));
            }
        }
        return plans;
    }

    public List<UpdateResult> update(ServerRegistry.Entry entry, List<UpdatePlan> plans,
                                     Fetcher fetcher, boolean allowStop) {
        List<UpdatePlan> changed = plans.stream().filter(UpdatePlan::changed).toList();
        List<UpdateResult> results = new ArrayList<>();
        for (UpdatePlan plan : plans) {
            if (!plan.changed()) {
                results.add(new UpdateResult(plan, plan.current(), null,
                        entry.layout().dir().resolve(plan.current().file()), plan.problem()));
            }
        }
        if (changed.isEmpty()) {
            return results;
        }
        requireStopped(entry, allowStop);
        ServerManifest manifest = ServerManifest.read(entry.layout().manifestFile());
        List<ServerManifest.Content> content = new ArrayList<>(manifest.content());
        for (UpdatePlan plan : changed) {
            Path oldFile = entry.layout().dir().resolve(plan.current().file());
            Path newFile = entry.layout().dir().resolve(plan.filePath());
            Path backup = null;
            if (Files.isRegularFile(oldFile)) {
                backup = entry.layout().dir().resolve(BACKUP_DIR)
                        .resolve(plan.current().slug())
                        .resolve(STAMP.format(Instant.now()))
                        .resolve(oldFile.getFileName().toString());
                try {
                    AtomicFiles.copy(oldFile, backup);
                } catch (IOException e) {
                    throw new ServerLoaderException("Не удалось сохранить старый файл " + oldFile
                            + ": " + e.getMessage(), e);
                }
            }
            Path cached = fetcher.fetch(plan.target().primaryFile());
            try {
                Files.createDirectories(newFile.getParent());
                AtomicFiles.copy(cached, newFile);
                if (!oldFile.equals(newFile)) {
                    Files.deleteIfExists(oldFile);
                }
            } catch (IOException e) {
                throw new ServerLoaderException("Не удалось обновить " + newFile + ": "
                        + e.getMessage(), e);
            }
            ServerManifest.Content item = new ServerManifest.Content(
                    plan.project().slug(), plan.project().id(), plan.project().title(),
                    plan.target().versionNumber(), plan.target().gameVersions(),
                    plan.target().loaders(), plan.filePath(), plan.target().primaryFile().sha512(),
                    Instant.now());
            for (int i = 0; i < content.size(); i++) {
                if (content.get(i).slug().equalsIgnoreCase(item.slug())) {
                    content.set(i, item);
                }
            }
            results.add(new UpdateResult(plan, item, backup, newFile, null));
        }
        manifest.withContent(content).write(entry.layout().manifestFile());
        return results;
    }

    public RemoveResult remove(ServerRegistry.Entry entry, String reference, boolean allowStop) {
        requireStopped(entry, allowStop);
        ContentTarget target = target(entry);
        ServerManifest manifest = ServerManifest.read(entry.layout().manifestFile());
        ServerManifest.Content managed = null;
        for (ServerManifest.Content content : manifest.content()) {
            if (content.slug().equalsIgnoreCase(reference)
                    || normalize(content.file()).equals(normalize(reference))) {
                managed = content;
                break;
            }
        }
        if (managed != null) {
            Path file = entry.layout().dir().resolve(managed.file());
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                throw new ServerLoaderException("Не удалось удалить " + file + ": " + e.getMessage(), e);
            }
            List<ServerManifest.Content> content = new ArrayList<>();
            for (ServerManifest.Content item : manifest.content()) {
                if (!item.slug().equalsIgnoreCase(managed.slug())) {
                    content.add(item);
                }
            }
            manifest.withContent(content).write(entry.layout().manifestFile());
            return new RemoveResult(managed, file, false);
        }
        Path base = entry.layout().dir().resolve(target.folder());
        Path file = reference.contains("/") || reference.contains("\\")
                ? entry.layout().dir().resolve(reference) : base.resolve(reference);
        file = file.toAbsolutePath().normalize();
        if (!file.startsWith(base) || !Files.isRegularFile(file)) {
            throw new ServerLoaderException("В " + base + " нет '" + reference
                    + "'. Что установлено: serverloader plugins list " + entry.name());
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось удалить " + file + ": " + e.getMessage(), e);
        }
        return new RemoveResult(null, file, true);
    }

    public static String projectId(String reference) {
        if (reference == null || reference.isBlank()) {
            throw new ServerLoaderException("Укажите slug проекта Modrinth или ссылку");
        }
        String trimmed = reference.trim();
        if (trimmed.contains("modrinth.com")) {
            String path = trimmed.substring(trimmed.indexOf("modrinth.com") + "modrinth.com".length());
            int query = path.indexOf('?');
            if (query >= 0) {
                path = path.substring(0, query);
            }
            String[] parts = path.split("/");
            for (int i = 0; i < parts.length - 1; i++) {
                if (List.of("plugin", "mod", "datapack").contains(parts[i]) && !parts[i + 1].isBlank()) {
                    return parts[i + 1];
                }
            }
            for (int i = parts.length - 1; i >= 0; i--) {
                if (!parts[i].isBlank()) {
                    return parts[i];
                }
            }
        }
        return trimmed;
    }

    public Modrinth.Version chooseVersion(Modrinth.Project project, List<Modrinth.Version> versions,
                                           ContentTarget target, String gameVersion,
                                           String requestedVersion) {
        List<Modrinth.Version> compatible = versions.stream()
                .filter(version -> intersects(version.loaders(), target.loaders()))
                .toList();
        if (requestedVersion != null && !requestedVersion.isBlank()) {
            String wanted = requestedVersion.trim();
            Optional<Modrinth.Version> exact = versions.stream()
                    .filter(version -> version.versionNumber().equalsIgnoreCase(wanted)
                            || version.id().equalsIgnoreCase(wanted))
                    .findFirst();
            if (exact.isEmpty()) {
                throw new ServerLoaderException("У проекта " + project.title() + " нет версии '"
                        + wanted + "'. Последние: " + versions.stream().limit(8)
                        .map(Modrinth.Version::versionNumber)
                        .collect(Collectors.joining(", ")));
            }
            Modrinth.Version version = exact.get();
            if (!compatible.contains(version)) {
                throw new ServerLoaderException("Версия " + version.versionNumber()
                        + " собрана для " + String.join(", ", version.loaders())
                        + ", а сервер ждёт " + String.join(", ", target.loaders()));
            }
            return version;
        }
        if (compatible.isEmpty()) {
            throw new ServerLoaderException("У проекта " + project.title() + " нет версий для "
                    + String.join(", ", target.loaders()) + ".");
        }
        List<Modrinth.Version> filtered = compatible;
        if (gameVersion != null) {
            filtered = compatible.stream()
                    .filter(version -> version.gameVersions().contains(gameVersion))
                    .toList();
            if (filtered.isEmpty()) {
                Modrinth.Version latest = compatible.getFirst();
                throw new ServerLoaderException("У проекта " + project.title() + " нет версии для "
                        + String.join(", ", target.loaders()) + " под Minecraft " + gameVersion
                        + ".\nПоследняя " + latest.versionNumber() + " поддерживает: "
                        + latest.gameVersions().stream().sorted(Versions::compare).limit(16)
                                .collect(Collectors.joining(", "))
                        + "\nДругая версия игры: --game-version <X>");
            }
        }
        return filtered.stream().filter(version -> "release".equals(version.versionType()))
                .findFirst().orElse(filtered.getFirst());
    }

    private static ServerManifest manifest(ServerRegistry.Entry entry) {
        if (Files.isRegularFile(entry.layout().manifestFile())) {
            return ServerManifest.read(entry.layout().manifestFile());
        }
        return entry.manifest();
    }

    private static String supported(ContentTarget target, ServerManifest manifest,
                                    ServerManifest.Content content) {
        if (!target.gameVersionRelevant() || manifest.core() == null) {
            return "—";
        }
        return content.gameVersions().contains(manifest.core().version()) ? "да" : "нет";
    }

    private static boolean intersects(List<String> loaders, List<String> wanted) {
        for (String loader : loaders) {
            for (String candidate : wanted) {
                if (loader.equalsIgnoreCase(candidate)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void requireStopped(ServerRegistry.Entry entry, boolean allowStop) {
        if (!ProcessControl.isRunning(entry.layout())) {
            return;
        }
        if (!allowStop) {
            throw new ServerLoaderException("Сервер " + entry.name() + " запущен — остановите его"
                    + " (serverloader stop " + entry.name() + ") или добавьте --stop");
        }
        ProcessControl.StopResult result = ProcessControl.stop(entry.layout());
        if (result == ProcessControl.StopResult.FAILED) {
            throw new ServerLoaderException("Не удалось остановить " + entry.name()
                    + ". Остановите вручную и повторите");
        }
    }

    private static String safeName(String fileName) {
        String name = Path.of(fileName).getFileName().toString();
        if (name.isBlank() || name.startsWith(".")) {
            throw new ServerLoaderException("Modrinth отдал подозрительное имя файла: " + fileName);
        }
        return name;
    }

    private static String normalize(String path) {
        return path == null ? "" : path.replace('\\', '/').toLowerCase(Locale.ROOT);
    }
}

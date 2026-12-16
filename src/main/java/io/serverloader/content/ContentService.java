package io.serverloader.content;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.run.ProcessControl;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import io.serverloader.util.AtomicFiles;
import io.serverloader.util.Versions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Установка контента из Modrinth и Hangar. Файлы кладутся в {@code plugins/} или {@code mods/},
 * учёт ведётся в {@code server.json → content}; required-зависимости Modrinth ставятся рекурсивно
 * (глубина до 5, без циклов и дублей), при неполной цепочке не ставится ничего.
 */
public final class ContentService {

    public static final String BACKUP_DIR = ".serverloader-plugin-backup";
    public static final String MODRINTH = "modrinth";
    public static final String HANGAR = "hangar";
    private static final int MAX_DEPTH = 5;
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    public interface Fetcher {
        Path fetch(ContentFile file);
    }

    public record ProjectInfo(String source, String id, String slug, String title,
                              String description, String category, int downloads,
                              Map<String, List<String>> platforms, String clientSide,
                              String serverSide) {

        public ProjectInfo {
            platforms = platforms == null ? Map.of() : Map.copyOf(platforms);
        }

        public boolean clientOnly() {
            return "modrinth".equals(source) && "required".equals(clientSide)
                    && "unsupported".equals(serverSide);
        }

        public String label() {
            return HANGAR.equals(source) ? "Hangar" : "Modrinth";
        }
    }

    public record Package(ProjectInfo project, String versionNumber, String versionType,
                          List<String> gameVersions, List<String> loaders, String platform,
                          ContentFile file, List<Modrinth.Dependency> dependencies) {

        public Package {
            gameVersions = gameVersions == null ? List.of() : List.copyOf(gameVersions);
            loaders = loaders == null ? List.of() : List.copyOf(loaders);
            dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
        }
    }

    public record AddPlan(Package root, List<Package> dependencies, ContentTarget target,
                          String gameVersion, String filePath, List<String> optional) {

        public AddPlan {
            dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
            optional = optional == null ? List.of() : List.copyOf(optional);
        }

        public ProjectInfo project() {
            return root.project();
        }

        public Package version() {
            return root;
        }

        public ContentFile file() {
            return root.file();
        }

        public List<Package> all() {
            List<Package> all = new ArrayList<>(dependencies);
            all.add(root);
            return all;
        }
    }

    public record AddResult(AddPlan plan, Path file, ServerManifest.Content content,
                            List<Package> installed, List<Path> files) {
    }

    public record Item(String name, String version, String file, String source, String supported,
                       boolean managed, boolean exists) {
    }

    public record UpdatePlan(ServerManifest.Content current, ProjectInfo project, Package target,
                             String filePath, String problem) {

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

    public record Reference(String source, String id) {
    }

    private final ServerLoaderHome home;
    private final Modrinth modrinth;
    private final Hangar hangar;

    public ContentService(ServerLoaderHome home, Modrinth modrinth, Hangar hangar) {
        this.home = home;
        this.modrinth = modrinth;
        this.hangar = hangar;
    }

    public ContentTarget target(ServerRegistry.Entry entry) {
        ServerManifest manifest = manifest(entry);
        return ContentTarget.forCore(manifest.core() == null ? null : manifest.core().id())
                .orElseThrow(() -> new ServerLoaderException("Для ядра "
                        + (manifest.core() == null ? "?" : manifest.core().id())
                        + " автоматическая установка контента не поддерживается:"
                        + " гибриды, vanilla, standalone и неизвестные ядра требуют ручной папки."));
    }

    /** Старый вызов без источника и зависимостей: Modrinth, required-зависимости включены. */
    public AddPlan planAdd(ServerRegistry.Entry entry, String reference, String requestedVersion,
                           String explicitGameVersion) {
        return planAdd(entry, reference, null, requestedVersion, explicitGameVersion, false);
    }

    public AddPlan planAdd(ServerRegistry.Entry entry, String reference, String sourceOption,
                           String requestedVersion, String explicitGameVersion, boolean noDeps) {
        ContentTarget target = target(entry);
        ServerManifest manifest = manifest(entry);
        Reference parsed = parseReference(reference, sourceOption);
        String gameVersion = explicitGameVersion == null || explicitGameVersion.isBlank()
                ? (target.gameVersionRelevant() ? manifest.core().version() : null)
                : explicitGameVersion.trim();
        AddPlan plan = HANGAR.equals(parsed.source())
                ? planHangar(entry, target, manifest, parsed.id(), requestedVersion, gameVersion,
                        noDeps)
                : planModrinth(entry, target, manifest, parsed.id(), requestedVersion, gameVersion,
                        noDeps);
        validateTargets(entry, plan);
        return plan;
    }

    private AddPlan planModrinth(ServerRegistry.Entry entry, ContentTarget target,
                                 ServerManifest manifest, String slug, String requestedVersion,
                                 String gameVersion, boolean noDeps) {
        Modrinth.Project project = modrinth.project(projectId(slug));
        ProjectInfo info = projectInfo(project);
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
        Package root = modrinthPackage(project, version, target);
        checkExisting(entry, manifest, info, root);
        List<String> optional = new ArrayList<>();
        Set<String> planned = new HashSet<>();
        planned.add(project.id());
        collectNonRequired(version, optional, planned);
        List<Package> dependencies = new ArrayList<>();
        if (!noDeps) {
            resolveDependencies(entry, manifest, target, gameVersion, project, version,
                    dependencies, optional, planned);
        }
        return new AddPlan(root, dependencies, target, gameVersion,
                target.folder() + "/" + safeName(root.file().filename()),
                optional.stream().distinct().toList());
    }

    private AddPlan planHangar(ServerRegistry.Entry entry, ContentTarget target,
                               ServerManifest manifest, String slug, String requestedVersion,
                               String gameVersion, boolean noDeps) {
        if (!target.hangarSupported()) {
            throw new ServerLoaderException("Hangar покрывает только Paper-платформы, Velocity и"
                    + " Waterfall. Для ядра " + manifest.core().id()
                    + " используйте Modrinth: serverloader plugins add " + entry.name()
                    + " " + slug);
        }
        String platform = target.hangarPlatform();
        Hangar.Project project = hangar.project(slug);
        if (!project.platforms().isEmpty() && !project.supports(platform)) {
            throw new ServerLoaderException("Проект " + project.title() + " нет на платформе "
                    + platform + " в Hangar. Платформы: "
                    + String.join(", ", project.platforms().keySet()));
        }
        ProjectInfo info = projectInfo(project);
        Hangar.Version version = chooseHangarVersion(project, platform, gameVersion,
                requestedVersion);
        Hangar.Download download = version.download(platform);
        Package root = hangarPackage(project, version, target, download);
        checkExisting(entry, manifest, info, root);
        List<String> optional = new ArrayList<>();
        Set<String> planned = new HashSet<>();
        planned.add(project.id());
        planned.add(project.slug().toLowerCase(Locale.ROOT));
        List<Package> dependencies = new ArrayList<>();
        if (!noDeps) {
            resolveHangarDependencies(entry, manifest, target, gameVersion, project, version,
                    dependencies, optional, planned);
        }
        return new AddPlan(root, dependencies, target, gameVersion,
                target.folder() + "/" + safeName(root.file().filename()),
                optional.stream().distinct().toList());
    }


    private void resolveHangarDependencies(ServerRegistry.Entry entry, ServerManifest manifest,
                                           ContentTarget target, String gameVersion,
                                           Hangar.Project rootProject, Hangar.Version rootVersion,
                                           List<Package> plans, List<String> optional,
                                           Set<String> planned) {
        String platform = target.hangarPlatform();
        Set<String> seen = new HashSet<>();
        Set<String> installedIds = new HashSet<>();
        Set<String> installedSlugs = new HashSet<>();
        for (ServerManifest.Content content : manifest.content()) {
            if (content.projectId() != null) {
                installedIds.add(content.projectId());
            }
            if (content.slug() != null) {
                installedSlugs.add(content.slug().toLowerCase(Locale.ROOT));
            }
        }
        Deque<HangarNode> queue = new ArrayDeque<>();
        enqueueHangar(rootVersion, platform, rootVersion.name(), 1, queue, optional, planned,
                installedIds, installedSlugs);
        while (!queue.isEmpty()) {
            HangarNode node = queue.removeFirst();
            Hangar.Dependency dependency = node.dependency();
            if (!dependency.required()) {
                continue;
            }
            if (node.depth() > MAX_DEPTH) {
                throw new ServerLoaderException("Цепочка Hangar-зависимостей " + rootProject.title()
                        + " глубже " + MAX_DEPTH + " уровней: " + node.parent() + " → "
                        + dependency.name() + ". Установка отменена.");
            }
            Hangar.Project dependencyProject = dependencyProject(dependency);
            if (seen.contains(dependencyProject.id())
                    || installedIds.contains(dependencyProject.id())
                    || installedSlugs.contains(dependencyProject.slug().toLowerCase(Locale.ROOT))) {
                continue;
            }
            Hangar.Version dependencyVersion = chooseHangarVersion(dependencyProject, platform,
                    gameVersion, null);
            Package pkg = hangarPackage(dependencyProject, dependencyVersion, target,
                    dependencyVersion.download(platform));
            plans.add(pkg);
            seen.add(dependencyProject.id());
            planned.add(dependencyProject.id());
            planned.add(dependencyProject.slug().toLowerCase(Locale.ROOT));
            enqueueHangar(dependencyVersion, platform, dependencyVersion.name(), node.depth() + 1,
                    queue, optional, planned, installedIds, installedSlugs);
        }
    }

    private void enqueueHangar(Hangar.Version version, String platform, String parent, int depth,
                               Deque<HangarNode> queue, List<String> optional,
                               Set<String> planned, Set<String> installedIds,
                               Set<String> installedSlugs) {
        for (Hangar.Dependency dependency : version.dependencies()) {
            if (dependency.platform() != null
                    && !dependency.platform().equalsIgnoreCase(platform)) {
                continue;
            }
            boolean known = dependency.projectId() != null
                    && (planned.contains(dependency.projectId())
                    || installedIds.contains(dependency.projectId()))
                    || planned.contains(dependency.name().toLowerCase(Locale.ROOT))
                    || installedSlugs.contains(dependency.name().toLowerCase(Locale.ROOT));
            if (!dependency.required()) {
                if (!known) {
                    optional.add("Hangar: " + dependency.name() + " (опционально)");
                }
                continue;
            }
            queue.add(new HangarNode(dependency, parent, depth));
        }
    }

    private Hangar.Project dependencyProject(Hangar.Dependency dependency) {
        if (dependency.projectId() != null) {
            try {
                return hangar.project(String.valueOf(dependency.projectId()));
            } catch (RuntimeException ignored) {
                // Hangar может не искать проект по числовому id: пробуем имя.
            }
        }
        List<Hangar.Project> found = hangar.search(dependency.name(), 20);
        List<Hangar.Project> matches = found.stream()
                .filter(project -> project.title().equalsIgnoreCase(dependency.name())
                        || project.slug().equalsIgnoreCase(dependency.name()))
                .toList();
        if (matches.size() == 1) {
            return matches.get(0);
        }
        if (matches.size() > 1) {
            throw new ServerLoaderException("Hangar-зависимость '" + dependency.name()
                    + "' неоднозначна: " + String.join(", ",
                    matches.stream().map(Hangar.Project::slug).toList()));
        }
        throw new ServerLoaderException("Hangar-зависимость '" + dependency.name()
                + "' не найдена в Hangar. Установка отменена.");
    }

    private record HangarNode(Hangar.Dependency dependency, String parent, int depth) {
    }

    private void resolveDependencies(ServerRegistry.Entry entry, ServerManifest manifest,
                                     ContentTarget target, String gameVersion,
                                     Modrinth.Project rootProject, Modrinth.Version rootVersion,
                                     List<Package> plans, List<String> optional,
                                     Set<String> planned) {
        Set<String> seen = new HashSet<>();
        seen.add(rootProject.id());
        Set<String> installedIds = new HashSet<>();
        Set<String> installedSlugs = new HashSet<>();
        for (ServerManifest.Content content : manifest.content()) {
            if (content.projectId() != null) {
                installedIds.add(content.projectId());
            }
            if (content.slug() != null) {
                installedSlugs.add(content.slug().toLowerCase(Locale.ROOT));
            }
        }

        Deque<Node> queue = new ArrayDeque<>();
        for (Modrinth.Dependency dependency : rootVersion.dependencies()) {
            queue.add(new Node(dependency, rootVersion.versionNumber(), 1));
        }
        while (!queue.isEmpty()) {
            Node node = queue.removeFirst();
            Modrinth.Dependency dependency = node.dependency();
            if ("optional".equals(dependency.type())) {
                if (dependency.projectId() == null
                        || !planned.contains(dependency.projectId())) {
                    optional.add(label(dependency));
                }
                continue;
            }
            if ("incompatible".equals(dependency.type())) {
                throw new ServerLoaderException("Версия " + rootProject.title() + " "
                        + rootVersion.versionNumber() + " несовместима с "
                        + label(dependency) + ". Установка отменена.");
            }
            if (!"required".equals(dependency.type())) {
                continue;
            }
            if (node.depth() > MAX_DEPTH) {
                throw new ServerLoaderException("Цепочка зависимостей " + rootProject.title()
                        + " глубже " + MAX_DEPTH + " уровней: " + node.parent() + " → "
                        + label(dependency) + ". Установка отменена.");
            }
            Modrinth.Project dependencyProject = dependencyProject(dependency, node.parent());
            if (seen.contains(dependencyProject.id())
                    || installedIds.contains(dependencyProject.id())
                    || installedSlugs.contains(dependencyProject.slug().toLowerCase(Locale.ROOT))) {
                continue;
            }
            Modrinth.Version dependencyVersion = dependencyVersion(dependencyProject, dependency,
                    target, gameVersion);
            planned.add(dependencyProject.id());
            collectNonRequired(dependencyVersion, optional, planned);
            Package pkg = modrinthPackage(dependencyProject, dependencyVersion, target);
            plans.add(pkg);
            seen.add(dependencyProject.id());
            for (Modrinth.Dependency child : dependencyVersion.dependencies()) {
                queue.add(new Node(child, dependencyVersion.versionNumber(), node.depth() + 1));
            }
        }
    }

    private void collectNonRequired(Modrinth.Version version, List<String> optional,
                                    Set<String> planned) {
        for (Modrinth.Dependency dependency : version.dependencies()) {
            if (dependency.projectId() != null && planned.contains(dependency.projectId())) {
                continue;
            }
            if ("optional".equals(dependency.type())) {
                optional.add(label(dependency));
            }
            if ("incompatible".equals(dependency.type())) {
                throw new ServerLoaderException("Версия " + version.versionNumber()
                        + " несовместима с " + label(dependency) + ". Установка отменена.");
            }
        }
    }

    private Modrinth.Project dependencyProject(Modrinth.Dependency dependency, String parent) {
        if (dependency.projectId() != null) {
            return modrinth.project(dependency.projectId());
        }
        if (dependency.versionId() != null) {
            Modrinth.Version pinned = modrinth.version(dependency.versionId());
            return modrinth.project(pinned.projectId());
        }
        throw new ServerLoaderException("Зависимость " + parent
                + " не указывает ни проект, ни версию — установить её нельзя");
    }

    private Modrinth.Version dependencyVersion(Modrinth.Project project,
                                               Modrinth.Dependency dependency,
                                               ContentTarget target, String gameVersion) {
        if (dependency.versionId() != null) {
            Modrinth.Version pinned = modrinth.version(dependency.versionId());
            boolean loadersOk = intersects(pinned.loaders(), target.loaders());
            boolean gameOk = gameVersion == null || pinned.gameVersions().contains(gameVersion);
            if (loadersOk && gameOk) {
                return pinned;
            }
        }
        return chooseVersion(project, modrinth.versions(project.slug()), target, gameVersion, null);
    }

    private Package modrinthPackage(Modrinth.Project project, Modrinth.Version version,
                                    ContentTarget target) {
        Modrinth.File file = version.primaryFile();
        if (file == null || file.url() == null) {
            throw new ServerLoaderException("У версии " + version.versionNumber()
                    + " проекта " + project.title() + " нет файла для скачивания");
        }
        if (file.sha512() == null || file.sha512().isBlank()) {
            throw new ServerLoaderException("Modrinth не отдал sha512 для " + file.filename()
                    + "; установка без проверки запрещена");
        }
        return new Package(projectInfo(project), version.versionNumber(), version.versionType(),
                version.gameVersions(), version.loaders(), null, ContentFile.modrinth(file),
                version.dependencies());
    }

    private Package hangarPackage(Hangar.Project project, Hangar.Version version,
                                  ContentTarget target, Hangar.Download download) {
        if (download == null) {
            throw new ServerLoaderException("У версии " + version.name() + " проекта "
                    + project.title() + " нет файла для платформы " + target.hangarPlatform());
        }
        if (download.sha256() == null || download.sha256().isBlank()) {
            throw new ServerLoaderException("Hangar не отдал sha256 для " + download.filename()
                    + "; установка без проверки запрещена");
        }
        String channel = version.channel() == null ? "release" : version.channel();
        String type = "release".equalsIgnoreCase(channel) ? "release"
                : channel.toLowerCase(Locale.ROOT);
        return new Package(projectInfo(project), version.name(), type,
                version.gameVersions(target.hangarPlatform()),
                List.of(target.hangarPlatform().toLowerCase(Locale.ROOT)),
                target.hangarPlatform(), ContentFile.hangar(download), List.of());
    }

    private Hangar.Version chooseHangarVersion(Hangar.Project project, String platform,
                                               String gameVersion, String requestedVersion) {
        if (requestedVersion != null && !requestedVersion.isBlank()) {
            Hangar.Version version;
            try {
                version = hangar.version(project.slug(), requestedVersion.trim());
            } catch (RuntimeException e) {
                throw new ServerLoaderException("У проекта " + project.title() + " нет версии '"
                        + requestedVersion + "' в Hangar", e);
            }
            checkHangarCompatibility(project, version, platform, gameVersion);
            return version;
        }
        List<Hangar.Version> releases = hangar.versions(project.slug(), platform, gameVersion, true);
        Optional<Hangar.Version> chosen = firstCompatible(project, releases, platform, gameVersion);
        if (chosen.isPresent()) {
            return chosen.get();
        }
        List<Hangar.Version> any = hangar.versions(project.slug(), platform, gameVersion, false);
        chosen = firstCompatible(project, any, platform, gameVersion);
        if (chosen.isEmpty()) {
            throw new ServerLoaderException("У проекта " + project.title() + " нет версий для "
                    + platform + (gameVersion == null ? "" : " под Minecraft " + gameVersion)
                    + " в Hangar. Платформы проекта: "
                    + String.join(", ", project.platforms().keySet()));
        }
        return chosen.get();
    }

    private Optional<Hangar.Version> firstCompatible(Hangar.Project project,
                                                     List<Hangar.Version> versions,
                                                     String platform, String gameVersion) {
        for (Hangar.Version version : versions) {
            if (version.download(platform) == null) {
                continue;
            }
            if (gameVersion != null && !version.gameVersions(platform).contains(gameVersion)) {
                continue;
            }
            return Optional.of(version);
        }
        return Optional.empty();
    }

    private void checkHangarCompatibility(Hangar.Project project, Hangar.Version version,
                                          String platform, String gameVersion) {
        if (version.download(platform) == null) {
            throw new ServerLoaderException("Версия " + version.name() + " проекта "
                    + project.title() + " не собрана для " + platform + " в Hangar");
        }
        if (gameVersion != null && !version.gameVersions(platform).contains(gameVersion)) {
            throw new ServerLoaderException("Версия " + version.name() + " проекта "
                    + project.title() + " не поддерживает Minecraft " + gameVersion
                    + " на " + platform + ". Поддерживает: "
                    + String.join(", ", version.gameVersions(platform).stream()
                    .sorted(Versions::compare).limit(20).toList()));
        }
    }

    private void validateTargets(ServerRegistry.Entry entry, AddPlan plan) {
        Set<String> paths = new HashSet<>();
        for (Package pkg : plan.all()) {
            String path = plan.target().folder() + "/" + safeName(pkg.file().filename());
            if (!paths.add(path.toLowerCase(Locale.ROOT))) {
                throw new ServerLoaderException("Два проекта ставят один файл: " + path
                        + ". Установка отменена.");
            }
            Path targetFile = entry.layout().dir().resolve(path);
            if (Files.exists(targetFile)) {
                throw new ServerLoaderException("Файл уже есть и не управляется утилитой: "
                        + targetFile + "\nУберите его или переименуйте, чтобы не перезаписать"
                        + " вручную положенный файл.");
            }
        }
    }

    private void checkExisting(ServerRegistry.Entry entry, ServerManifest manifest,
                               ProjectInfo project, Package pkg) {
        for (ServerManifest.Content item : manifest.content()) {
            if (item.slug() != null && item.slug().equalsIgnoreCase(project.slug())) {
                throw new ServerLoaderException("Контент " + project.slug() + " уже установлен как "
                        + item.file() + ". Обновить: serverloader plugins update "
                        + entry.name() + " " + project.slug());
            }
            if (item.projectId() != null && item.projectId().equals(project.id())) {
                throw new ServerLoaderException("Проект " + project.title()
                        + " уже установлен как " + item.file());
            }
        }
    }

    public AddResult add(ServerRegistry.Entry entry, AddPlan plan, Fetcher fetcher,
                         boolean allowStop) {
        requireStopped(entry, allowStop);
        List<Package> packages = plan.all();
        List<Path> cached = new ArrayList<>();
        for (Package pkg : packages) {
            cached.add(fetcher.fetch(pkg.file()));
        }
        List<Path> written = new ArrayList<>();
        try {
            for (int i = 0; i < packages.size(); i++) {
                Path target = entry.layout().dir().resolve(
                        plan.target().folder() + "/" + safeName(packages.get(i).file().filename()));
                Files.createDirectories(target.getParent());
                AtomicFiles.copy(cached.get(i), target);
                written.add(target);
            }
        } catch (IOException e) {
            deleteQuietly(written);
            throw new ServerLoaderException("Не удалось положить файлы контента: " + e.getMessage(), e);
        }

        ServerManifest manifest = ServerManifest.read(entry.layout().manifestFile());
        List<ServerManifest.Content> content = new ArrayList<>(manifest.content());
        Instant now = Instant.now();
        List<ServerManifest.Content> installed = new ArrayList<>();
        for (Package pkg : packages) {
            ServerManifest.Content item = content(pkg,
                    plan.target().folder() + "/" + safeName(pkg.file().filename()), now);
            content.add(item);
            installed.add(item);
        }
        try {
            manifest.withContent(content).write(entry.layout().manifestFile());
        } catch (RuntimeException e) {
            deleteQuietly(written);
            throw e;
        }
        return new AddResult(plan, written.getLast(), installed.getLast(), plan.all(), written);
    }

    public List<Item> list(ServerRegistry.Entry entry) {
        ContentTarget target = target(entry);
        ServerManifest manifest = manifest(entry);
        List<Item> items = new ArrayList<>();
        Set<String> managedFiles = new HashSet<>();
        for (ServerManifest.Content content : manifest.content()) {
            Path file = entry.layout().dir().resolve(content.file());
            managedFiles.add(normalize(content.file()));
            items.add(new Item(content.name(), content.version(), content.file(),
                    content.hangar() ? "Hangar" : "Modrinth",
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
                if (content.hangar()) {
                    plans.add(planHangarUpdate(target, content, gameVersion));
                } else {
                    plans.add(planModrinthUpdate(target, content, gameVersion));
                }
            } catch (ServerLoaderException e) {
                plans.add(new UpdatePlan(content, null, null, content.file(), e.getMessage()));
            }
        }
        return plans;
    }

    private UpdatePlan planModrinthUpdate(ContentTarget target, ServerManifest.Content content,
                                          String gameVersion) {
        Modrinth.Project project = modrinth.project(content.slug());
        if (project.clientOnly() || "unsupported".equals(project.serverSide())) {
            return new UpdatePlan(content, projectInfo(project), null, content.file(),
                    "проект больше не поддерживает сервер");
        }
        Modrinth.Version version = chooseVersion(project, modrinth.versions(content.slug()),
                target, gameVersion, null);
        Package pkg = modrinthPackage(project, version, target);
        return new UpdatePlan(content, pkg.project(), pkg,
                target.folder() + "/" + safeName(pkg.file().filename()), null);
    }

    private UpdatePlan planHangarUpdate(ContentTarget target, ServerManifest.Content content,
                                        String gameVersion) {
        if (!target.hangarSupported()) {
            throw new ServerLoaderException("Hangar-запись некуда обновить: ядро не поддерживает"
                    + " платформы Hangar");
        }
        String platform = content.platform() == null ? target.hangarPlatform() : content.platform();
        Hangar.Project project = hangar.project(content.slug());
        Hangar.Version version = chooseHangarVersion(project, platform,
                target.gameVersionRelevant() ? gameVersion : null, null);
        Package pkg = hangarPackage(project, version, target, version.download(platform));
        return new UpdatePlan(content, pkg.project(), pkg,
                target.folder() + "/" + safeName(pkg.file().filename()), null);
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
            Path cached = fetcher.fetch(plan.target().file());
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
            ServerManifest.Content item = content(plan.target(), plan.filePath(), Instant.now());
            for (int i = 0; i < content.size(); i++) {
                if (content.get(i).slug().equalsIgnoreCase(item.slug())
                        && content.get(i).source().equalsIgnoreCase(item.source())) {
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

    public Reference parseReference(String reference, String sourceOption) {
        if (reference == null || reference.isBlank()) {
            throw new ServerLoaderException("Укажите slug проекта или ссылку");
        }
        String trimmed = reference.trim();
        String source = sourceOption == null || sourceOption.isBlank() ? null
                : sourceOption.trim().toLowerCase(Locale.ROOT);
        if (source != null && !List.of(MODRINTH, HANGAR).contains(source)) {
            throw new ServerLoaderException("--source: modrinth или hangar, получено: " + sourceOption);
        }
        String id;
        int colon = trimmed.indexOf(':');
        if (colon > 0 && List.of(MODRINTH, HANGAR)
                .contains(trimmed.substring(0, colon).toLowerCase(Locale.ROOT))) {
            String prefix = trimmed.substring(0, colon).toLowerCase(Locale.ROOT);
            if (source != null && !source.equals(prefix)) {
                throw new ServerLoaderException("Источник в ссылке (" + prefix
                        + ") не совпадает с --source " + source);
            }
            source = prefix;
            id = trimmed.substring(colon + 1);
        } else {
            id = trimmed;
        }
        if (source == null && id.contains("hangar.papermc.io")) {
            source = HANGAR;
        }
        if (source == null) {
            source = MODRINTH;
        }
        if (HANGAR.equals(source)) {
            id = hangarId(id);
        }
        return new Reference(source, id);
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

    private static String hangarId(String reference) {
        if (reference.contains("hangar.papermc.io")) {
            String path = reference.substring(reference.indexOf("hangar.papermc.io")
                    + "hangar.papermc.io".length());
            int query = path.indexOf('?');
            if (query >= 0) {
                path = path.substring(0, query);
            }
            String[] parts = path.split("/");
            for (int i = 0; i < parts.length - 1; i++) {
                if (List.of("plugins", "projects").contains(parts[i]) && !parts[i + 1].isBlank()) {
                    return parts[i + 1];
                }
            }
            for (int i = parts.length - 1; i >= 0; i--) {
                if (!parts[i].isBlank()) {
                    return parts[i];
                }
            }
        }
        return reference;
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

    private static ProjectInfo projectInfo(Modrinth.Project project) {
        return new ProjectInfo(MODRINTH, project.id(), project.slug(), project.title(),
                null, project.projectType(), project.downloads(), Map.of(),
                project.clientSide(), project.serverSide());
    }

    private static ProjectInfo projectInfo(Hangar.Project project) {
        return new ProjectInfo(HANGAR, project.id(), project.slug(), project.title(),
                project.description(), project.category(), project.downloads(),
                project.platforms(), null, "required");
    }

    private static ServerManifest.Content content(Package pkg, String path, Instant now) {
        return new ServerManifest.Content(
                pkg.project().slug(), pkg.project().id(), pkg.project().title(),
                pkg.versionNumber(), pkg.gameVersions(), pkg.loaders(), path,
                pkg.file().hash(), now, pkg.project().source(), pkg.platform(),
                pkg.file().algorithm());
    }

    private String label(Modrinth.Dependency dependency) {
        if (dependency.projectId() == null) {
            return "версия " + dependency.versionId();
        }
        try {
            Modrinth.Project project = modrinth.project(dependency.projectId());
            return project.title() + " (" + project.slug() + ")";
        } catch (RuntimeException e) {
            return "проект " + dependency.projectId();
        }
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
            throw new ServerLoaderException("Источник отдал подозрительное имя файла: " + fileName);
        }
        return name;
    }

    private static String normalize(String path) {
        return path == null ? "" : path.replace('\\', '/').toLowerCase(Locale.ROOT);
    }

    private static void deleteQuietly(List<Path> paths) {
        for (Path path : paths) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // файл мог не появиться или уже удалён
            }
        }
    }

    private record Node(Modrinth.Dependency dependency, String parent, int depth) {
    }
}

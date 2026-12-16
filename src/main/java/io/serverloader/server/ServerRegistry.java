package io.serverloader.server;

import io.serverloader.home.ServerLoaderHome;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/** Поиск серверов в доме: свои (с server.json) и чужие папки, которые просто лежат рядом. */
public final class ServerRegistry {

    public record Entry(String name, ServerLayout layout, ServerManifest manifest) {

        public boolean managed() {
            return manifest != null && ServerManifest.MANAGED_BY.equals(manifest.managedBy());
        }

        public boolean adopted() {
            return manifest != null && manifest.isAdopted();
        }

        public boolean running() {
            return RunningInfo.read(layout).map(info -> info.matchesRunningServer(layout.dir())).orElse(false);
        }
    }

    private final ServerLoaderHome home;

    public ServerRegistry(ServerLoaderHome home) {
        this.home = home;
    }

    public List<Entry> all() {
        Map<Path, Entry> entries = new LinkedHashMap<>();
        Path serversDir = home.serversDir();
        if (Files.isDirectory(serversDir)) {
            try (Stream<Path> dirs = Files.list(serversDir)) {
                dirs.filter(Files::isDirectory)
                        .filter(dir -> !dir.getFileName().toString().startsWith("."))
                        .forEach(dir -> entries.put(normalized(dir), entry(dir)));
            } catch (IOException ignored) {
                // список всё равно покажет то, что успели прочитать
            }
        }
        for (AdoptedIndex.Entry adopted : AdoptedIndex.load(home).entries()) {
            Path dir = adopted.dir();
            if (!Files.isDirectory(dir)) {
                continue;
            }
            if (entries.containsKey(normalized(dir))) {
                continue;
            }
            ServerLayout layout = ServerLayout.of(dir);
            ServerManifest manifest = readManifest(layout);
            entries.put(normalized(dir), new Entry(adopted.name(), layout, manifest));
        }
        List<Entry> result = new ArrayList<>(entries.values());
        result.sort(Comparator.comparing(Entry::name));
        return result;
    }

    public List<Entry> managed() {
        return all().stream().filter(Entry::managed).toList();
    }

    public List<Entry> unmanaged() {
        return all().stream().filter(entry -> !entry.managed()).toList();
    }

    /** Найти сервер по имени: сначала в доме, потом по явному пути. */
    public Optional<Entry> find(String nameOrPath) {
        ServerLayout layout = resolve(nameOrPath);
        if (!Files.isDirectory(layout.dir())) {
            return Optional.empty();
        }
        return Optional.of(entry(layout.dir()));
    }

    public ServerLayout resolve(String nameOrPath) {
        Path direct = Path.of(nameOrPath);
        if (direct.isAbsolute() || nameOrPath.contains("/") || nameOrPath.contains("\\")) {
            return ServerLayout.of(direct);
        }
        ServerLayout inHome = ServerLayout.of(home.serverDir(nameOrPath));
        if (Files.isDirectory(inHome.dir())) {
            return inHome;
        }
        return AdoptedIndex.load(home).find(nameOrPath)
                .map(ServerLayout::of)
                .orElse(inHome);
    }

    private Entry entry(Path dir) {
        ServerLayout layout = ServerLayout.of(dir);
        ServerManifest manifest = readManifest(layout);
        String name = manifest != null && manifest.name() != null && !manifest.name().isBlank()
                ? manifest.name() : dir.getFileName().toString();
        return new Entry(name, layout, manifest);
    }

    private ServerManifest readManifest(ServerLayout layout) {
        if (!ServerManifest.exists(layout.manifestFile())) {
            return null;
        }
        try {
            return ServerManifest.read(layout.manifestFile());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Path normalized(Path dir) {
        return dir.toAbsolutePath().normalize();
    }

    public List<ServerPropertiesProbe> probes() {
        return all().stream().map(entry -> new ServerPropertiesProbe(entry.name(),
                ServerProperties.portOrDefault(entry.layout(), 25565))).toList();
    }

    public record ServerPropertiesProbe(String name, int port) {
    }
}

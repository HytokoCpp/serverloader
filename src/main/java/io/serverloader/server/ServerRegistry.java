package io.serverloader.server;

import io.serverloader.home.ServerLoaderHome;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Поиск серверов в доме: свои (с server.json) и чужие папки, которые просто лежат рядом. */
public final class ServerRegistry {

    public record Entry(String name, ServerLayout layout, ServerManifest manifest) {

        public boolean managed() {
            return manifest != null && ServerManifest.MANAGED_BY.equals(manifest.managedBy());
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
        List<Entry> entries = new ArrayList<>();
        Path serversDir = home.serversDir();
        if (!Files.isDirectory(serversDir)) {
            return entries;
        }
        try (Stream<Path> dirs = Files.list(serversDir)) {
            dirs.filter(Files::isDirectory)
                    .filter(dir -> !dir.getFileName().toString().startsWith("."))
                    .forEach(dir -> entries.add(entry(dir)));
        } catch (IOException e) {
            return entries;
        }
        entries.sort(Comparator.comparing(Entry::name));
        return entries;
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
        return ServerLayout.of(home.serverDir(nameOrPath));
    }

    private Entry entry(Path dir) {
        ServerLayout layout = ServerLayout.of(dir);
        ServerManifest manifest = null;
        if (ServerManifest.exists(layout.manifestFile())) {
            try {
                manifest = ServerManifest.read(layout.manifestFile());
            } catch (RuntimeException e) {
                manifest = null;
            }
        }
        return new Entry(dir.getFileName().toString(), layout, manifest);
    }

    public List<ServerPropertiesProbe> probes() {
        return all().stream().map(entry -> new ServerPropertiesProbe(entry.name(),
                ServerProperties.portOrDefault(entry.layout(), 25565))).toList();
    }

    public record ServerPropertiesProbe(String name, int port) {
    }
}

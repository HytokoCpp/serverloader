package io.serverloader.server;

import io.serverloader.backup.BackupFilter;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.run.ProcessControl;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Миры сервера: основной из level-name, его размерные папки DIM-1/DIM1 и отдельные миры
 * Bukkit-формата (*_nether, *_the_end). Список строится по папке и не требует запуска сервера.
 */
public final class Worlds {

    public static final String TYPE_OVERWORLD = "overworld";
    public static final String TYPE_NETHER = "nether";
    public static final String TYPE_END = "end";
    public static final String TYPE_DIMENSION = "dimension";

    public record World(String name, Path dir, String type, long bytes, long files,
                        Instant modified, boolean inBackup) {
    }

    private Worlds() {
    }

    public static String levelName(ServerLayout layout) {
        String name = ServerProperties.value(layout.propertiesFile(), "level-name");
        if (name == null || name.isBlank()) {
            return "world";
        }
        Path root = layout.dir();
        Path resolved = root.resolve(name).normalize();
        if (!resolved.startsWith(root)) {
            throw new ServerLoaderException("level-name '" + name + "' выходит за папку сервера");
        }
        return name;
    }

    public static List<World> list(ServerRegistry.Entry entry) {
        ServerLayout layout = entry.layout();
        Path root = layout.dir();
        String level = levelName(layout);
        Map<Path, World> worlds = new LinkedHashMap<>();
        add(worlds, root, root.resolve(level), TYPE_OVERWORLD, true);
        add(worlds, root, root.resolve(level + "_nether"), TYPE_NETHER, false);
        add(worlds, root, root.resolve(level + "_the_end"), TYPE_END, false);
        add(worlds, root, root.resolve(level).resolve("DIM-1"), TYPE_NETHER, false);
        add(worlds, root, root.resolve(level).resolve("DIM1"), TYPE_END, false);
        Path dimensions = root.resolve(level).resolve("dimensions");
        if (Files.isDirectory(dimensions)) {
            try (Stream<Path> namespaces = Files.list(dimensions)) {
                namespaces.filter(Files::isDirectory).forEach(namespace -> {
                    try (Stream<Path> entries = Files.list(namespace)) {
                        entries.filter(Files::isDirectory)
                                .forEach(dimension -> add(worlds, root, dimension, null, false));
                    } catch (IOException e) {
                        throw new ServerLoaderException("Не удалось прочитать " + namespace + ": "
                                + e.getMessage(), e);
                    }
                });
            } catch (IOException e) {
                throw new ServerLoaderException("Не удалось прочитать " + dimensions + ": "
                        + e.getMessage(), e);
            }
        }
        try (Stream<Path> children = Files.list(root)) {
            children.filter(Files::isDirectory)
                    .filter(child -> child.getFileName().toString().endsWith("_nether")
                            || child.getFileName().toString().endsWith("_the_end"))
                    .forEach(child -> add(worlds, root, child, null, false));
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + root + ": " + e.getMessage(), e);
        }
        List<World> result = new ArrayList<>(worlds.values());
        result.sort(Comparator.comparing(World::name));
        return result;
    }

    private static void add(Map<Path, World> worlds, Path root, Path dir, String hintedType,
                            boolean excludeNestedDimensions) {
        Path normalized = dir.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized) || worlds.containsKey(normalized)) {
            return;
        }
        if (!normalized.startsWith(root.toAbsolutePath().normalize())) {
            return;
        }
        String name = root.toAbsolutePath().normalize().relativize(normalized)
                .toString().replace('\\', '/');
        String base = normalized.getFileName().toString();
        String type = hintedType != null ? hintedType
                : base.equals("overworld") ? TYPE_OVERWORLD
                : base.equals("DIM-1") || base.equals("the_nether") || base.endsWith("_nether")
                        ? TYPE_NETHER
                : base.equals("DIM1") || base.equals("the_end") || base.endsWith("_the_end")
                        ? TYPE_END
                : TYPE_DIMENSION;
        Size size = size(normalized, excludeNestedDimensions);
        worlds.put(normalized, new World(name, normalized, type, size.bytes(), size.files(),
                size.modified(), !BackupFilter.excluded(name)));
    }

    private record Size(long bytes, long files, Instant modified) {
    }

    private static Size size(Path dir, boolean excludeNestedDimensions) {
        long bytes = 0;
        long files = 0;
        FileTime modified = null;
        Path dimensions = dir.resolve("dimensions");
        Path dim1 = dir.resolve("DIM-1");
        Path dimEnd = dir.resolve("DIM1");
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path path : walk.toList()) {
                if (excludeNestedDimensions && (path.startsWith(dimensions)
                        || path.startsWith(dim1) || path.startsWith(dimEnd))) {
                    continue;
                }
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                files++;
                bytes += Files.size(path);
                FileTime time = Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS);
                if (modified == null || time.compareTo(modified) > 0) {
                    modified = time;
                }
            }
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать мир " + dir + ": " + e.getMessage(), e);
        }
        return new Size(bytes, files, modified == null ? null : modified.toInstant());
    }

    public static World find(ServerRegistry.Entry entry, String query) {
        String wanted = query.replace('\\', '/');
        while (wanted.endsWith("/")) {
            wanted = wanted.substring(0, wanted.length() - 1);
        }
        List<World> worlds = list(entry);
        for (World world : worlds) {
            if (world.name().equalsIgnoreCase(wanted)) {
                return world;
            }
        }
        String target = wanted;
        List<World> matches = worlds.stream()
                .filter(world -> world.dir().getFileName().toString().equalsIgnoreCase(target)
                        || world.name().endsWith("/" + target))
                .toList();
        if (matches.size() == 1) {
            return matches.get(0);
        }
        if (matches.size() > 1) {
            throw new ServerLoaderException("Мир '" + query + "' неоднозначен: "
                    + String.join(", ", matches.stream().map(World::name).toList()));
        }
        throw new ServerLoaderException("Мир '" + query + "' не найден. Что есть: "
                + (worlds.isEmpty() ? "миров нет" : String.join(", ",
                worlds.stream().map(World::name).toList())));
    }

    public static void delete(ServerRegistry.Entry entry, World world) {
        if (ProcessControl.isRunning(entry.layout())) {
            throw new ServerLoaderException("Сервер " + entry.name() + " запущен — остановите его"
                    + " перед удалением мира (serverloader stop " + entry.name() + ")");
        }
        Path root = entry.layout().dir().toAbsolutePath().normalize();
        Path dir = world.dir().toAbsolutePath().normalize();
        if (!dir.startsWith(root)) {
            throw new ServerLoaderException("Мир " + dir + " находится вне папки сервера");
        }
        if (Files.isSymbolicLink(dir)) {
            throw new ServerLoaderException("Мир " + world.name() + " — символическая ссылка;"
                    + " удалите её вручную");
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось удалить мир " + world.name() + ": "
                    + e.getMessage(), e);
        }
    }
}

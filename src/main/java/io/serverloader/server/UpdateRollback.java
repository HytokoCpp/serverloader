package io.serverloader.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.AtomicFiles;
import io.serverloader.util.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Точка отката {@code update --to}: корневые jar-файлы сервера и предыдущий {@code server.json}
 * копируются в скрытую {@code .serverloader-rollback/}. Бэкап мира сюда не входит — его делает
 * {@code backup create}; после подмены хватит вернуть jar и поля core/jar.
 */
public final class UpdateRollback {

    public static final String DIR = ".serverloader-rollback";
    public static final String FILE = "rollback.json";
    private static final String MANIFEST = "server.json";
    private static final String JARS = "jars";

    private UpdateRollback() {
    }

    public record Point(int schema, Instant created, ServerManifest.Core core, ServerManifest.Jar jar,
                         List<String> jars) {

        public Point {
            schema = schema <= 0 ? 1 : schema;
            jars = jars == null ? List.of() : List.copyOf(jars);
        }
    }

    public static Point save(ServerLayout layout, ServerManifest manifest) {
        Path dir = layout.dir().resolve(DIR);
        deleteTree(dir);
        try {
            Files.createDirectories(dir.resolve(JARS));
            List<String> jars = new ArrayList<>();
            try (Stream<Path> entries = Files.list(layout.dir())) {
                entries.filter(Files::isRegularFile)
                        .filter(file -> file.getFileName().toString().endsWith(".jar"))
                        .forEach(file -> {
                            try {
                                AtomicFiles.copy(file, dir.resolve(JARS).resolve(file.getFileName().toString()));
                                jars.add(file.getFileName().toString());
                            } catch (IOException e) {
                                throw new ServerLoaderException("Не удалось сохранить точку отката "
                                        + file + ": " + e.getMessage(), e);
                            }
                        });
            } catch (IOException e) {
                throw new ServerLoaderException("Не удалось перечислить jar в " + layout.dir()
                        + ": " + e.getMessage(), e);
            }
            AtomicFiles.copy(layout.manifestFile(), dir.resolve(MANIFEST));
            Point point = new Point(1, Instant.now(), manifest.core(), manifest.jar(), jars);
            Json.write(dir.resolve(FILE), toJson(point));
            return point;
        } catch (IOException e) {
            deleteTree(dir);
            throw new ServerLoaderException("Не удалось создать точку отката в " + dir
                    + ": " + e.getMessage(), e);
        }
    }

    public static Optional<Point> load(ServerLayout layout) {
        Path file = layout.dir().resolve(DIR).resolve(FILE);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            JsonObject json = Json.read(file);
            JsonObject core = json.getAsJsonObject("core");
            JsonObject jar = json.getAsJsonObject("jar");
            List<String> jars = new ArrayList<>();
            JsonArray array = json.getAsJsonArray("jars");
            if (array != null) {
                array.forEach(element -> jars.add(element.getAsString()));
            }
            return Optional.of(new Point(
                    Json.intValue(json, "schema", 1),
                    parseInstant(Json.string(json, "created")),
                    core == null ? null : new ServerManifest.Core(
                            Json.string(core, "id"),
                            Json.string(core, "version"),
                            Json.string(core, "build")),
                    jar == null ? null : new ServerManifest.Jar(
                            Json.string(jar, "file"),
                            Json.string(jar, "algo"),
                            Json.string(jar, "checksum")),
                    jars));
        } catch (IOException | RuntimeException e) {
            throw new ServerLoaderException("Не удалось прочитать точку отката " + file
                    + ": " + e.getMessage(), e);
        }
    }

    /** Возвращает jar-файлы и поля core/jar; профили, имя и мир не меняются. */
    public static Point restore(ServerLayout layout) {
        Point point = load(layout).orElseThrow(() -> new ServerLoaderException(
                "Точки отката нет: " + layout.dir().resolve(DIR)
                        + "\nОна создаётся только командой update <имя> --to <версия>"));
        Path dir = layout.dir().resolve(DIR);
        for (String name : point.jars()) {
            Path saved = dir.resolve(JARS).resolve(name);
            if (!Files.isRegularFile(saved)) {
                throw new ServerLoaderException("В точке отката нет " + saved);
            }
            try {
                AtomicFiles.copy(saved, layout.dir().resolve(name));
            } catch (IOException e) {
                throw new ServerLoaderException("Не удалось вернуть " + name + ": " + e.getMessage(), e);
            }
        }
        Path previous = dir.resolve(MANIFEST);
        if (Files.isRegularFile(previous)) {
            ServerManifest old = ServerManifest.read(previous);
            ServerManifest current = ServerManifest.read(layout.manifestFile());
            current.withCore(old.core()).withJar(old.jar()).write(layout.manifestFile());
        } else if (point.core() != null) {
            ServerManifest current = ServerManifest.read(layout.manifestFile());
            current.withCore(point.core()).withJar(point.jar()).write(layout.manifestFile());
        }
        deleteTree(dir);
        return point;
    }

    public static void clear(ServerLayout layout) {
        deleteTree(layout.dir().resolve(DIR));
    }

    private static JsonObject toJson(Point point) {
        JsonObject json = new JsonObject();
        json.addProperty("schema", point.schema());
        json.addProperty("created", point.created() == null ? null : point.created().toString());
        JsonObject core = new JsonObject();
        if (point.core() != null) {
            core.addProperty("id", point.core().id());
            core.addProperty("version", point.core().version());
            if (point.core().build() != null) {
                core.addProperty("build", point.core().build());
            }
        }
        json.add("core", core);
        JsonObject jar = new JsonObject();
        if (point.jar() != null) {
            jar.addProperty("file", point.jar().file());
            jar.addProperty("algo", point.jar().algo());
            jar.addProperty("checksum", point.jar().checksum());
        }
        json.add("jar", jar);
        JsonArray jars = new JsonArray();
        point.jars().forEach(jars::add);
        json.add("jars", jars);
        return json;
    }

    private static Instant parseInstant(String value) {
        try {
            return value == null ? null : Instant.parse(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void deleteTree(Path path) {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            for (Path item : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(item);
            }
        } catch (IOException ignored) {
            // точка отката перезапишется следующей командой
        }
    }
}

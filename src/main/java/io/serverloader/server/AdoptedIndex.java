package io.serverloader.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.util.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@code adopted.json} в доме утилиты: имена серверов, принятых через {@code adopt} из папок вне
 * {@code servers/}. {@link ServerRegistry} иначе видит только свой каталог, а принятый сервер
 * должен находиться по имени так же, как созданный.
 */
public final class AdoptedIndex {

    public static final String FILE_NAME = "adopted.json";
    public static final int CURRENT_SCHEMA = 1;

    public record Entry(String name, Path dir) {
    }

    private final Map<String, Path> servers;

    private AdoptedIndex(Map<String, Path> servers) {
        this.servers = servers;
    }

    public static AdoptedIndex load(ServerLoaderHome home) {
        Path file = home.root().resolve(FILE_NAME);
        Map<String, Path> servers = new LinkedHashMap<>();
        if (!Files.isRegularFile(file)) {
            return new AdoptedIndex(servers);
        }
        try {
            JsonObject json = Json.read(file);
            JsonElement element = json.get("servers");
            if (element != null && element.isJsonObject()) {
                JsonObject entries = element.getAsJsonObject();
                for (String name : entries.keySet()) {
                    JsonElement value = entries.get(name);
                    if (value != null && value.isJsonPrimitive()) {
                        servers.put(name, Path.of(value.getAsString()).toAbsolutePath().normalize());
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            throw new ServerLoaderException("Не удалось прочитать " + file + ": " + e.getMessage(), e);
        }
        return new AdoptedIndex(servers);
    }

    public List<Entry> entries() {
        List<Entry> entries = new ArrayList<>();
        servers.forEach((name, dir) -> entries.add(new Entry(name, dir)));
        return entries;
    }

    public Optional<Path> find(String name) {
        return Optional.ofNullable(servers.get(name));
    }

    /** Запоминает имя и папку принятого сервера; одно имя — одна папка. */
    public static void register(ServerLoaderHome home, String name, Path dir) {
        AdoptedIndex index = load(home);
        Path normalized = dir.toAbsolutePath().normalize();
        Map<String, Path> updated = new LinkedHashMap<>();
        index.servers.forEach((existingName, existingDir) -> {
            if (!existingDir.equals(normalized)) {
                updated.put(existingName, existingDir);
            }
        });
        updated.put(name, normalized);
        Path file = home.root().resolve(FILE_NAME);
        JsonObject json = new JsonObject();
        json.addProperty("schema", CURRENT_SCHEMA);
        JsonObject entries = new JsonObject();
        updated.forEach((entryName, entryDir) -> entries.addProperty(entryName, entryDir.toString()));
        json.add("servers", entries);
        try {
            Json.write(file, json);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + file + ": " + e.getMessage(), e);
        }
    }
}

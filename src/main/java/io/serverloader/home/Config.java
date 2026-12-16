package io.serverloader.home;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** {@code config.json} дома утилиты: Java по умолчанию и установленные сервисы автозапуска. */
public record Config(int schema, Integer defaultJava, Map<String, Service> services) {

    public static final int CURRENT_SCHEMA = 1;

    /** Один установленный сервис; ключ в config.json — имя сервера. */
    public record Service(String name, String profile, String platform, String unitPath,
                          String serverDir, boolean restart, boolean system, Instant installedAt) {
    }

    public Config {
        if (schema <= 0) {
            schema = CURRENT_SCHEMA;
        }
        services = services == null ? Map.of() : Map.copyOf(services);
    }

    /** Совместимость со старыми вызовами без сервисов. */
    public Config(int schema, Integer defaultJava) {
        this(schema, defaultJava, Map.of());
    }

    public static Config defaults() {
        return new Config(CURRENT_SCHEMA, null, Map.of());
    }

    public static Config load(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return defaults();
        }
        try {
            JsonObject json = Json.read(file);
            Integer java = json.has("defaultJava") && !json.get("defaultJava").isJsonNull()
                    ? json.get("defaultJava").getAsInt()
                    : null;
            Map<String, Service> services = new TreeMap<>();
            if (json.has("services") && json.get("services").isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry
                        : json.getAsJsonObject("services").entrySet()) {
                    if (!entry.getValue().isJsonObject()) {
                        continue;
                    }
                    JsonObject item = entry.getValue().getAsJsonObject();
                    services.put(entry.getKey(), new Service(
                            entry.getKey(),
                            Json.string(item, "profile"),
                            Json.string(item, "platform"),
                            Json.string(item, "unitPath"),
                            Json.string(item, "serverDir"),
                            item.has("restart") && item.get("restart").getAsBoolean(),
                            item.has("system") && item.get("system").getAsBoolean(),
                            parseInstant(Json.string(item, "installedAt"))));
                }
            }
            return new Config(Json.intValue(json, "schema", CURRENT_SCHEMA), java, services);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + file + ": " + e.getMessage(), e);
        }
    }

    public Optional<Integer> defaultJavaOrDefault() {
        return Optional.ofNullable(defaultJava);
    }

    public Config withDefaultJava(Integer major) {
        return new Config(schema, major, services);
    }

    public Config withService(Service service) {
        Map<String, Service> updated = new LinkedHashMap<>(services);
        updated.put(service.name(), service);
        return new Config(schema, defaultJava, updated);
    }

    public Config withoutService(String name) {
        Map<String, Service> updated = new LinkedHashMap<>(services);
        updated.remove(name);
        return new Config(schema, defaultJava, updated);
    }

    public Optional<Service> service(String name) {
        return Optional.ofNullable(services.get(name));
    }

    public void save(Path file) {
        JsonObject json = new JsonObject();
        json.addProperty("schema", schema);
        if (defaultJava != null) {
            json.addProperty("defaultJava", defaultJava);
        }
        if (!services.isEmpty()) {
            JsonObject servicesJson = new JsonObject();
            for (Service service : services.values()) {
                JsonObject item = new JsonObject();
                if (service.profile() != null) {
                    item.addProperty("profile", service.profile());
                }
                if (service.platform() != null) {
                    item.addProperty("platform", service.platform());
                }
                if (service.unitPath() != null) {
                    item.addProperty("unitPath", service.unitPath());
                }
                if (service.serverDir() != null) {
                    item.addProperty("serverDir", service.serverDir());
                }
                item.addProperty("restart", service.restart());
                item.addProperty("system", service.system());
                if (service.installedAt() != null) {
                    item.addProperty("installedAt", service.installedAt().toString());
                }
                servicesJson.add(service.name(), item);
            }
            json.add("services", servicesJson);
        }
        try {
            io.serverloader.util.Json.write(file, json);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + file + ": " + e.getMessage(), e);
        }
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }
}

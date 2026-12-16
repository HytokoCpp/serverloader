package io.serverloader.home;

import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** {@code config.json} дома утилиты: пока только Java по умолчанию. */
public record Config(int schema, Integer defaultJava) {

    public static final int CURRENT_SCHEMA = 1;

    public Config {
        if (schema <= 0) {
            schema = CURRENT_SCHEMA;
        }
    }

    public static Config defaults() {
        return new Config(CURRENT_SCHEMA, null);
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
            return new Config(Json.intValue(json, "schema", CURRENT_SCHEMA), java);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + file + ": " + e.getMessage(), e);
        }
    }

    public Optional<Integer> defaultJavaOrDefault() {
        return Optional.ofNullable(defaultJava);
    }

    public Config withDefaultJava(Integer major) {
        return new Config(schema, major);
    }

    public void save(Path file) {
        JsonObject json = new JsonObject();
        json.addProperty("schema", schema);
        if (defaultJava != null) {
            json.addProperty("defaultJava", defaultJava);
        }
        try {
            io.serverloader.util.Json.write(file, json);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + file + ": " + e.getMessage(), e);
        }
    }
}

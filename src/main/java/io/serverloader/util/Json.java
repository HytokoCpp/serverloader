package io.serverloader.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Единая точка работы с JSON: один Gson с включённой печатью и null-полями выключенными. */
public final class Json {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private static final Gson COMPACT = new GsonBuilder()
            .disableHtmlEscaping()
            .create();

    private Json() {
    }

    public static JsonObject parse(String text) {
        try {
            return JsonParser.parseString(text).getAsJsonObject();
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Ответ не является JSON-объектом: " + e.getMessage(), e);
        }
    }

    public static JsonElement parseAny(String text) {
        try {
            return JsonParser.parseString(text);
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Ответ не является JSON: " + e.getMessage(), e);
        }
    }

    public static JsonObject read(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (JsonParseException e) {
            throw new IOException("Не удалось разобрать JSON в " + file + ": " + e.getMessage(), e);
        }
    }

    public static void write(Path file, JsonElement element) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        AtomicFiles.writeString(file, GSON.toJson(element) + System.lineSeparator());
    }

    public static String pretty(Object value) {
        return GSON.toJson(value);
    }

    public static String compact(Object value) {
        return COMPACT.toJson(value);
    }

    public static String string(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            return null;
        }
        return element.getAsString();
    }

    public static String requiredString(JsonObject object, String name) {
        String value = string(object, name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("В JSON нет обязательного поля '" + name + "'");
        }
        return value;
    }

    public static int intValue(JsonObject object, String name, int fallback) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        return element.getAsInt();
    }

    public static boolean boolValue(JsonObject object, String name, boolean fallback) {
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        return element.getAsBoolean();
    }
}

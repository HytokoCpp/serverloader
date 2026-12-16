package io.serverloader.meta.paper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Разбор ответов PaperMC v3 API (v2 выключен: он отвечает {@code 410 sunset}).
 * Список билдов приходит массивом, у каждого билда jar лежит в {@code downloads["server:default"]}.
 */
public final class PaperBuilds {

    private PaperBuilds() {
    }

    public record Build(int id, String time, String channel, String fileName, String url, String sha256, long size) {

        public boolean isStable() {
            return channel == null || channel.isBlank() || "STABLE".equalsIgnoreCase(channel);
        }
    }

    public static List<Build> parse(String body) {
        JsonElement root = Json.parseAny(body);
        JsonArray array = root.isJsonArray() ? root.getAsJsonArray() : new JsonArray();
        List<Build> builds = new ArrayList<>();
        for (JsonElement element : array) {
            builds.add(parseBuild(element.getAsJsonObject()));
        }
        builds.sort(Comparator.comparingInt(Build::id).reversed());
        return List.copyOf(builds);
    }

    private static Build parseBuild(JsonObject entry) {
        JsonObject downloads = entry.getAsJsonObject("downloads");
        if (downloads == null || downloads.isEmpty()) {
            throw new ServerLoaderException("В билде Paper нет файлов для скачивания");
        }
        JsonObject download = downloads.has("server:default")
                ? downloads.getAsJsonObject("server:default")
                : downloads.getAsJsonObject(downloads.keySet().iterator().next());
        JsonObject checksums = download.getAsJsonObject("checksums");
        String sha256 = checksums == null ? null : Json.string(checksums, "sha256");
        if (sha256 == null || sha256.isBlank()) {
            throw new ServerLoaderException("PaperMC не отдал sha256 для билда " + Json.intValue(entry, "id", -1));
        }
        return new Build(
                Json.intValue(entry, "id", -1),
                Json.string(entry, "time"),
                Json.string(entry, "channel"),
                Json.requiredString(download, "name"),
                Json.requiredString(download, "url"),
                sha256,
                download.has("size") ? download.get("size").getAsLong() : -1L);
    }

    /** Версии проекта приходят группами ("1.21" → ["1.21.11", ...]) в порядке от новых к старым. */
    public static List<String> parseVersions(String body) {
        JsonObject root = Json.parse(body);
        JsonObject versions = root.getAsJsonObject("versions");
        List<String> flattened = new ArrayList<>();
        if (versions == null) {
            return flattened;
        }
        for (String group : versions.keySet()) {
            JsonArray groupVersions = versions.getAsJsonArray(group);
            for (JsonElement version : groupVersions) {
                flattened.add(version.getAsString());
            }
        }
        return List.copyOf(flattened);
    }
}

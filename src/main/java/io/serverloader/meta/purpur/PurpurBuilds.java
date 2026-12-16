package io.serverloader.meta.purpur;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import io.serverloader.util.Versions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Разбор ответов api.purpurmc.org/v2: список версий, билды версии и md5 конкретного билда. */
public final class PurpurBuilds {

    private PurpurBuilds() {
    }

    public static List<String> parseVersions(String body) {
        JsonObject root = Json.parse(body);
        JsonArray array = root.getAsJsonArray("versions");
        if (array == null) {
            return List.of();
        }
        List<String> versions = new ArrayList<>();
        for (JsonElement element : array) {
            versions.add(element.getAsString());
        }
        versions.sort((left, right) -> Versions.compare(right, left));
        return List.copyOf(versions);
    }

    public static List<String> parseBuildIds(String body) {
        JsonObject root = Json.parse(body);
        JsonObject builds = root.getAsJsonObject("builds");
        if (builds == null || !builds.has("all")) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        for (JsonElement element : builds.getAsJsonArray("all")) {
            ids.add(element.getAsString());
        }
        ids.sort(Comparator.comparingInt((String id) -> Integer.parseInt(id)).reversed());
        return List.copyOf(ids);
    }

    public static String latestBuild(String body) {
        JsonObject root = Json.parse(body);
        JsonObject builds = root.getAsJsonObject("builds");
        return builds == null ? null : Json.string(builds, "latest");
    }

    public static String parseMd5(String body) {
        JsonObject root = Json.parse(body);
        String md5 = Json.string(root, "md5");
        if (md5 == null || md5.isBlank()) {
            throw new ServerLoaderException("Purpur не отдал md5 для билда");
        }
        return md5;
    }
}

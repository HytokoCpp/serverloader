package io.serverloader.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.net.Http;
import io.serverloader.util.Json;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Hangar API v1 (hangar.papermc.io): проекты, версии по платформам, прямые ссылки на файлы. */
public final class HangarClient implements Hangar {

    public static final String API = "https://hangar.papermc.io/api/v1";

    private final Http http;

    public HangarClient(Http http) {
        this.http = http;
    }

    @Override
    public List<Project> search(String query, int limit) {
        String url = API + "/projects?q=" + query(query)
                + "&limit=" + Math.max(1, Math.min(limit, 100)) + "&offset=0";
        return parseSearch(http.getString(url));
    }

    @Override
    public Project project(String slug) {
        return parseProject(http.getString(API + "/projects/" + path(slug)));
    }

    @Override
    public List<Version> versions(String slug, String platform, String gameVersion,
                                  boolean releaseOnly) {
        StringBuilder url = new StringBuilder(API).append("/projects/").append(path(slug))
                .append("/versions?limit=50&offset=0");
        if (platform != null && !platform.isBlank()) {
            url.append("&platform=").append(query(platform));
        }
        if (gameVersion != null && !gameVersion.isBlank()) {
            url.append("&platformVersion=").append(query(gameVersion));
        }
        if (releaseOnly) {
            url.append("&channel=Release");
        }
        return parseVersions(http.getString(url.toString()));
    }

    @Override
    public Version version(String slug, String version) {
        return parseVersion(http.getString(API + "/projects/" + path(slug) + "/versions/"
                + path(version)));
    }

    public static List<Project> parseSearch(String body) {
        JsonElement root = Json.parseAny(body);
        return parseProjectArray(root.isJsonObject() ? root.getAsJsonObject().get("result") : root);
    }

    public static Project parseProject(String body) {
        return project(Json.parseAny(body).getAsJsonObject());
    }

    public static List<Version> parseVersions(String body) {
        JsonElement root = Json.parseAny(body);
        JsonElement result = root.isJsonObject() ? root.getAsJsonObject().get("result") : root;
        List<Version> versions = new ArrayList<>();
        if (result == null || !result.isJsonArray()) {
            return versions;
        }
        for (JsonElement element : result.getAsJsonArray()) {
            versions.add(version(element.getAsJsonObject()));
        }
        return versions;
    }

    public static Version parseVersion(String body) {
        return version(Json.parseAny(body).getAsJsonObject());
    }

    private static List<Project> parseProjectArray(JsonElement result) {
        List<Project> projects = new ArrayList<>();
        if (result == null || !result.isJsonArray()) {
            return projects;
        }
        for (JsonElement element : result.getAsJsonArray()) {
            projects.add(project(element.getAsJsonObject()));
        }
        return projects;
    }

    private static Project project(JsonObject project) {
        JsonObject namespace = object(project, "namespace");
        String slug = namespace == null ? Json.string(project, "slug")
                : Json.string(namespace, "slug");
        String id = Json.string(project, "id");
        JsonObject stats = object(project, "stats");
        return new Project(
                id == null ? slug : id,
                slug,
                Json.string(project, "name"),
                Json.string(project, "description"),
                Json.string(project, "category"),
                stats == null ? 0 : Json.intValue(stats, "downloads", 0),
                platforms(object(project, "supportedPlatforms")));
    }

    private static Version version(JsonObject version) {
        JsonObject channel = object(version, "channel");
        String channelName = channel == null ? null : Json.string(channel, "name");
        Map<String, List<String>> gameVersions = new LinkedHashMap<>();
        JsonObject platformDependencies = object(version, "platformDependencies");
        if (platformDependencies != null) {
            for (Map.Entry<String, JsonElement> entry : platformDependencies.entrySet()) {
                gameVersions.put(entry.getKey(), strings(entry.getValue()));
            }
        }
        Map<String, Download> downloads = new LinkedHashMap<>();
        JsonObject downloadsJson = object(version, "downloads");
        if (downloadsJson != null) {
            for (Map.Entry<String, JsonElement> entry : downloadsJson.entrySet()) {
                if (!entry.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject download = entry.getValue().getAsJsonObject();
                String url = Json.string(download, "downloadUrl");
                JsonObject fileInfo = object(download, "fileInfo");
                if (url == null || fileInfo == null) {
                    continue;
                }
                downloads.put(entry.getKey(), new Download(
                        url,
                        Json.string(fileInfo, "name"),
                        Json.intValue(fileInfo, "sizeBytes", 0),
                        Json.string(fileInfo, "sha256Hash")));
            }
        }
        List<Dependency> dependencies = new ArrayList<>();
        JsonObject pluginDependencies = object(version, "pluginDependencies");
        if (pluginDependencies != null) {
            for (Map.Entry<String, JsonElement> entry : pluginDependencies.entrySet()) {
                if (!entry.getValue().isJsonArray()) {
                    continue;
                }
                for (JsonElement element : entry.getValue().getAsJsonArray()) {
                    JsonObject dependency = element.getAsJsonObject();
                    String platform = Json.string(dependency, "platform");
                    dependencies.add(new Dependency(
                            Json.string(dependency, "name"),
                            Json.intValue(dependency, "projectId", 0) == 0 ? null
                                    : Json.intValue(dependency, "projectId", 0),
                            Json.boolValue(dependency, "required", false),
                            platform == null ? entry.getKey() : platform));
                }
            }
        }
        return new Version(
                Json.string(version, "id"),
                Json.string(version, "name"),
                channelName,
                gameVersions,
                downloads,
                dependencies);
    }

    private static JsonObject object(JsonObject json, String name) {
        JsonElement element = json.get(name);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static Map<String, List<String>> platforms(JsonObject json) {
        Map<String, List<String>> platforms = new LinkedHashMap<>();
        if (json == null) {
            return platforms;
        }
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            platforms.put(entry.getKey(), strings(entry.getValue()));
        }
        return platforms;
    }

    private static List<String> strings(JsonElement element) {
        List<String> values = new ArrayList<>();
        if (element == null || !element.isJsonArray()) {
            return values;
        }
        for (JsonElement item : element.getAsJsonArray()) {
            values.add(item.getAsString());
        }
        return values;
    }

    private static String query(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8)
                .replace("+", "%20");
    }

    private static String path(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8)
                .replace("+", "%2B");
    }
}

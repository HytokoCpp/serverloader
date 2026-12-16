package io.serverloader.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.net.Http;
import io.serverloader.util.Json;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Modrinth v2: поиск, проект и список версий. Формат ответов разбирается статически, чтобы тесты
 * проверяли его на фикстурах без сети. */
public final class ModrinthClient implements Modrinth {

    public static final String API = "https://api.modrinth.com/v2";

    private final Http http;

    public ModrinthClient(Http http) {
        this.http = http;
    }

    @Override
    public List<SearchHit> search(String query, String projectType, int limit) {
        StringBuilder url = new StringBuilder(API).append("/search?query=")
                .append(encode(query == null ? "" : query))
                .append("&limit=").append(Math.max(1, Math.min(limit, 100)))
                .append("&index=relevance");
        if (projectType != null && !projectType.isBlank()) {
            url.append("&facets=").append(encode("[[\"project_type:" + projectType + "\"]]"));
        }
        return parseSearch(http.getString(url.toString()));
    }

    @Override
    public Project project(String idOrSlug) {
        return parseProject(http.getString(API + "/project/" + encode(idOrSlug)));
    }

    @Override
    public List<Version> versions(String idOrSlug) {
        return parseVersions(http.getString(API + "/project/" + encode(idOrSlug) + "/version"));
    }

    @Override
    public Version version(String id) {
        return parseVersion(http.getString(API + "/version/" + encode(id)));
    }

    public static List<SearchHit> parseSearch(String body) {
        JsonArray hits = Json.parse(body).getAsJsonArray("hits");
        List<SearchHit> result = new ArrayList<>();
        if (hits == null) {
            return result;
        }
        for (JsonElement element : hits) {
            JsonObject hit = element.getAsJsonObject();
            result.add(new SearchHit(
                    Json.string(hit, "project_id"),
                    Json.string(hit, "slug"),
                    Json.string(hit, "title"),
                    Json.string(hit, "description"),
                    Json.intValue(hit, "downloads", 0),
                    Json.string(hit, "client_side"),
                    Json.string(hit, "server_side"),
                    strings(hit, "categories"),
                    strings(hit, "versions"),
                    strings(hit, "all_project_types")));
        }
        return result;
    }

    public static Project parseProject(String body) {
        JsonObject project = Json.parse(body);
        return new Project(
                Json.string(project, "id"),
                Json.string(project, "slug"),
                Json.string(project, "title"),
                Json.string(project, "project_type"),
                strings(project, "all_project_types"),
                Json.string(project, "client_side"),
                Json.string(project, "server_side"),
                strings(project, "loaders"),
                strings(project, "game_versions"),
                Json.intValue(project, "downloads", 0));
    }

    public static Version parseVersion(String body) {
        JsonObject version = Json.parseAny(body).getAsJsonObject();
        return version(version);
    }

    public static List<Version> parseVersions(String body) {
        JsonElement root = Json.parseAny(body);
        List<Version> result = new ArrayList<>();
        if (!root.isJsonArray()) {
            return result;
        }
        for (JsonElement element : root.getAsJsonArray()) {
            result.add(version(element.getAsJsonObject()));
        }
        return result;
    }

    private static Version version(JsonObject version) {
        List<File> files = new ArrayList<>();
        JsonArray filesJson = version.getAsJsonArray("files");
        if (filesJson != null) {
            for (JsonElement fileElement : filesJson) {
                JsonObject file = fileElement.getAsJsonObject();
                JsonObject hashes = file.has("hashes") ? file.getAsJsonObject("hashes") : null;
                files.add(new File(
                        Json.string(file, "url"),
                        Json.string(file, "filename"),
                        Json.boolValue(file, "primary", false),
                        longValue(file, "size"),
                        hashes == null ? null : Json.string(hashes, "sha512")));
            }
        }
        List<Dependency> dependencies = new ArrayList<>();
        JsonArray dependenciesJson = version.getAsJsonArray("dependencies");
        if (dependenciesJson != null) {
            for (JsonElement dependencyElement : dependenciesJson) {
                JsonObject dependency = dependencyElement.getAsJsonObject();
                dependencies.add(new Dependency(
                        Json.string(dependency, "version_id"),
                        Json.string(dependency, "project_id"),
                        Json.string(dependency, "dependency_type")));
            }
        }
        return new Version(
                Json.string(version, "id"),
                Json.string(version, "project_id"),
                Json.string(version, "name"),
                Json.string(version, "version_number"),
                Json.string(version, "version_type"),
                strings(version, "game_versions"),
                strings(version, "loaders"),
                parseInstant(Json.string(version, "date_published")),
                files,
                dependencies);
    }

    private static List<String> strings(JsonObject json, String name) {
        List<String> values = new ArrayList<>();
        JsonArray array = json.getAsJsonArray(name);
        if (array != null) {
            array.forEach(element -> values.add(element.getAsString()));
        }
        return values;
    }

    private static long longValue(JsonObject json, String name) {
        JsonElement element = json.get(name);
        return element == null || element.isJsonNull() ? 0 : element.getAsLong();
    }

    private static Instant parseInstant(String value) {
        try {
            return value == null ? null : Instant.parse(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}

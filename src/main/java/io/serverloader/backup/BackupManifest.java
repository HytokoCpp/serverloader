package io.serverloader.backup;

import com.google.gson.JsonObject;
import io.serverloader.server.Profile;
import io.serverloader.util.Json;
import java.time.Instant;

/**
 * {@code backup-manifest.json} внутри архива: что за сервер, когда и из чего собран бэкап.
 * {@code sha256} — хеш содержимого (путь + NUL + байты каждого файла по порядку), он проверяется
 * при восстановлении, чтобы не развернуть половину архива.
 */
public record BackupManifest(
        int schema,
        String name,
        Instant created,
        String coreId,
        String version,
        String build,
        String profileName,
        Profile profile,
        int files,
        long bytes,
        String sha256) {

    public static final int CURRENT_SCHEMA = 1;
    public static final String FILE_NAME = "backup-manifest.json";

    public BackupManifest {
        schema = schema <= 0 ? CURRENT_SCHEMA : schema;
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("schema", schema);
        json.addProperty("name", name);
        json.addProperty("created", created == null ? null : created.toString());
        json.addProperty("core", coreId);
        json.addProperty("version", version);
        json.addProperty("build", build);
        json.addProperty("profileName", profileName);
        if (profile != null) {
            json.add("profile", profile.toJson());
        }
        json.addProperty("files", files);
        json.addProperty("bytes", bytes);
        json.addProperty("sha256", sha256);
        return json;
    }

    public static BackupManifest fromJson(JsonObject json) {
        Profile profile = null;
        if (json.has("profile") && json.get("profile").isJsonObject()) {
            profile = Profile.fromJson(json.getAsJsonObject("profile"));
        }
        return new BackupManifest(
                Json.intValue(json, "schema", CURRENT_SCHEMA),
                Json.string(json, "name"),
                parseInstant(Json.string(json, "created")),
                Json.string(json, "core"),
                Json.string(json, "version"),
                Json.string(json, "build"),
                Json.string(json, "profileName"),
                profile,
                Json.intValue(json, "files", 0),
                longValue(json, "bytes"),
                Json.string(json, "sha256"));
    }

    public String coreLine() {
        if (coreId == null || coreId.isBlank()) {
            return "-";
        }
        return coreId + (version == null || version.isBlank() ? "" : " " + version);
    }

    public String profileLine() {
        return profileName == null || profileName.isBlank() ? "-" : profileName;
    }

    private static Instant parseInstant(String value) {
        try {
            return value == null ? null : Instant.parse(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static long longValue(JsonObject json, String name) {
        var element = json.get(name);
        return element == null || element.isJsonNull() ? 0 : element.getAsLong();
    }
}

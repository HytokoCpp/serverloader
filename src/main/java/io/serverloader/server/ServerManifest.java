package io.serverloader.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import io.serverloader.util.Text;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code server.json} — манифест сервера, поставленного утилитой. Его наличие и есть признак
 * «свой»: папка без него показывается в list как unmanaged и никогда не меняется автоматически.
 */
public record ServerManifest(
        int schema,
        String managedBy,
        String name,
        Core core,
        Jar jar,
        Instant created,
        Instant updated,
        String defaultProfile,
        Map<String, Profile> profiles,
        String status) {

    public static final int CURRENT_SCHEMA = 1;
    public static final String MANAGED_BY = "serverloader";
    public static final String FILE_NAME = "server.json";
    public static final String STATUS_MANAGED = "managed";
    public static final String STATUS_ADOPTED = "adopted";

    public record Core(String id, String version, String build) {

        public String buildOrDash() {
            return build == null || build.isBlank() ? "-" : build;
        }
    }

    public record Jar(String file, String algo, String checksum) {
    }

    public ServerManifest {
        profiles = profiles == null ? Map.of() : Map.copyOf(profiles);
        defaultProfile = defaultProfile == null || defaultProfile.isBlank() ? Profile.DEFAULT_NAME : defaultProfile;
        if (schema <= 0) {
            schema = CURRENT_SCHEMA;
        }
        status = status == null || status.isBlank() ? STATUS_MANAGED : status;
    }

    public boolean isAdopted() {
        return STATUS_ADOPTED.equals(status);
    }

    /** Сервер, поставленный не утилитой: core, version и файл запуска найдены в готовой папке. */
    public static ServerManifest adopted(String name, String coreId, String version, String build,
                                          String jarFile, Profile profile) {
        Instant now = Instant.now();
        Map<String, Profile> profiles = new LinkedHashMap<>();
        profiles.put(Profile.DEFAULT_NAME, profile);
        return new ServerManifest(CURRENT_SCHEMA, MANAGED_BY, name,
                new Core(coreId, version, build),
                new Jar(jarFile, "none", ""),
                now, now, Profile.DEFAULT_NAME, profiles, STATUS_ADOPTED);
    }

    public static ServerManifest create(String name, String coreId, String version, String build,
                                        String jarFile, String algo, String checksum, Profile profile) {
        Instant now = Instant.now();
        Map<String, Profile> profiles = new LinkedHashMap<>();
        profiles.put(Profile.DEFAULT_NAME, profile);
        return new ServerManifest(CURRENT_SCHEMA, MANAGED_BY, name,
                new Core(coreId, version, build),
                new Jar(jarFile, algo, checksum),
                now, now, Profile.DEFAULT_NAME, profiles, STATUS_MANAGED);
    }

    public static ServerManifest read(Path file) {
        try {
            return fromJson(Json.read(file));
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + file + ": " + e.getMessage(), e);
        }
    }

    public static boolean exists(Path file) {
        return Files.isRegularFile(file);
    }

    public ServerManifest withCore(Core newCore) {
        return new ServerManifest(schema, managedBy, name, newCore, jar, created, Instant.now(),
                defaultProfile, profiles, status);
    }

    public ServerManifest withJar(Jar newJar) {
        return new ServerManifest(schema, managedBy, name, core, newJar, created, Instant.now(),
                defaultProfile, profiles, status);
    }

    public ServerManifest withProfile(String profileName, Profile profile) {
        Map<String, Profile> updated = new LinkedHashMap<>(profiles);
        updated.put(profileName, profile);
        return new ServerManifest(schema, managedBy, name, core, jar, created, Instant.now(),
                defaultProfile, updated, status);
    }

    public ServerManifest withoutProfile(String profileName) {
        Map<String, Profile> updated = new LinkedHashMap<>(profiles);
        updated.remove(profileName);
        String newDefault = defaultProfile;
        if (defaultProfile.equals(profileName)) {
            newDefault = updated.keySet().stream().findFirst().orElse(Profile.DEFAULT_NAME);
        }
        return new ServerManifest(schema, managedBy, name, core, jar, created, Instant.now(),
                newDefault, updated, status);
    }

    public ServerManifest withDefaultProfile(String profileName) {
        if (!profiles.containsKey(profileName)) {
            throw new ServerLoaderException("Профиля '" + profileName + "' нет у сервера " + name);
        }
        return new ServerManifest(schema, managedBy, name, core, jar, created, Instant.now(),
                profileName, profiles, status);
    }

    public Profile profile(String requested) {
        String key = requested == null || requested.isBlank() ? defaultProfile : requested;
        Profile profile = profiles.get(key);
        if (profile == null) {
            throw new ServerLoaderException("Профиля '" + key + "' нет. Доступны: "
                    + String.join(", ", profiles.keySet()));
        }
        return profile;
    }

    public String jarFile() {
        return jar != null && jar.file() != null && !jar.file().isBlank() ? jar.file() : "server.jar";
    }

    public void write(Path file) {
        try {
            Json.write(file, toJson());
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + file + ": " + e.getMessage(), e);
        }
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("schema", schema);
        json.addProperty("managedBy", managedBy);
        json.addProperty("name", name);
        if (core != null) {
            JsonObject coreJson = new JsonObject();
            coreJson.addProperty("id", core.id());
            coreJson.addProperty("version", core.version());
            if (core.build() != null) {
                coreJson.addProperty("build", core.build());
            }
            json.add("core", coreJson);
        }
        if (jar != null) {
            JsonObject jarJson = new JsonObject();
            jarJson.addProperty("file", jar.file());
            jarJson.addProperty("algo", jar.algo());
            jarJson.addProperty("checksum", jar.checksum());
            json.add("jar", jarJson);
        }
        json.addProperty("created", created == null ? null : created.toString());
        json.addProperty("updated", updated == null ? null : updated.toString());
        json.addProperty("defaultProfile", defaultProfile);
        json.addProperty("status", status);
        JsonObject profilesJson = new JsonObject();
        profiles.forEach((key, profile) -> profilesJson.add(key, profile.toJson()));
        json.add("profiles", profilesJson);
        return json;
    }

    public static ServerManifest fromJson(JsonObject json) {
        String managedBy = Json.string(json, "managedBy");
        if (managedBy == null) {
            throw new ServerLoaderException("В server.json нет поля managedBy — это не наш сервер");
        }
        JsonObject coreJson = json.has("core") && json.get("core").isJsonObject()
                ? json.getAsJsonObject("core") : null;
        Core core = coreJson == null ? null : new Core(
                Json.string(coreJson, "id"),
                Json.string(coreJson, "version"),
                Json.string(coreJson, "build"));
        JsonObject jarJson = json.has("jar") && json.get("jar").isJsonObject()
                ? json.getAsJsonObject("jar") : null;
        Jar jar = jarJson == null ? null : new Jar(
                Json.string(jarJson, "file"),
                Json.string(jarJson, "algo"),
                Json.string(jarJson, "checksum"));
        Map<String, Profile> profiles = new LinkedHashMap<>();
        if (json.has("profiles") && json.get("profiles").isJsonObject()) {
            JsonObject profilesJson = json.getAsJsonObject("profiles");
            for (String key : profilesJson.keySet()) {
                JsonElement element = profilesJson.get(key);
                if (element != null && element.isJsonObject()) {
                    profiles.put(key, Profile.fromJson(element.getAsJsonObject()));
                }
            }
        }
        return new ServerManifest(
                Json.intValue(json, "schema", CURRENT_SCHEMA),
                managedBy,
                Json.string(json, "name"),
                core,
                jar,
                parseInstant(Json.string(json, "created")),
                parseInstant(Json.string(json, "updated")),
                Json.string(json, "defaultProfile"),
                profiles,
                Json.string(json, "status"));
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public String summary() {
        return core == null ? "нет данных о ядре"
                : core.id() + " " + core.version() + (core.build() == null ? "" : " build " + core.build())
                        + ", обновлён " + Text.timestamp(updated);
    }
}

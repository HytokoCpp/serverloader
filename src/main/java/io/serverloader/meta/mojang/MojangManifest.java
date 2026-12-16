package io.serverloader.meta.mojang;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import java.util.ArrayList;
import java.util.List;

/** Разбор {@code version_manifest_v2.json}. */
public record MojangManifest(String latestRelease, String latestSnapshot, List<Version> versions) {

    public record Version(String id, String type, String url, String sha1, String releaseTime) {

        public boolean isRelease() {
            return "release".equalsIgnoreCase(type);
        }
    }

    public static MojangManifest parse(String body) {
        JsonObject root = Json.parse(body);
        JsonObject latest = root.getAsJsonObject("latest");
        List<Version> versions = new ArrayList<>();
        JsonArray array = root.has("versions") && root.get("versions").isJsonArray()
                ? root.getAsJsonArray("versions")
                : new JsonArray();
        for (JsonElement element : array) {
            JsonObject entry = element.getAsJsonObject();
            versions.add(new Version(
                    Json.requiredString(entry, "id"),
                    Json.string(entry, "type"),
                    Json.string(entry, "url"),
                    Json.string(entry, "sha1"),
                    Json.string(entry, "releaseTime")));
        }
        if (versions.isEmpty()) {
            throw new ServerLoaderException("Манифест Mojang не содержит версий");
        }
        return new MojangManifest(
                latest == null ? null : Json.string(latest, "release"),
                latest == null ? null : Json.string(latest, "snapshot"),
                List.copyOf(versions));
    }

    public List<Version> releases() {
        return versions.stream().filter(Version::isRelease).toList();
    }

    public Version findRelease(String id) {
        return versions.stream()
                .filter(Version::isRelease)
                .filter(version -> version.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new ServerLoaderException("Mojang не знает версии '" + id + "'."
                        + " Стабильные версии: " + String.join(", ", firstReleases(5))));
    }

    public List<String> firstReleases(int limit) {
        return releases().stream().map(Version::id).limit(limit).toList();
    }
}

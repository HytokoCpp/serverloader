package io.serverloader.meta.fabric;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.util.Json;
import java.util.ArrayList;
import java.util.List;

/**
 * Серверный профиль из fabric-подобной meta: {@code /versions/loader/{game}/{loader}/server/json}.
 * Из него собирается launch jar и список библиотек; формат общий у Fabric, Quilt и LegacyFabric.
 */
public record FabricProfile(String id, String inheritsFrom, String mainClass, String launcherMainClass,
                            List<Library> libraries) {

    public static final String DEFAULT_LAUNCHER = "net.fabricmc.loader.impl.launch.server.FabricServerLauncher";

    /** Библиотека профиля; {@code natives} — клиентская нативная библиотека, серверу она не нужна. */
    public record Library(String name, String url, boolean natives) {

        public String baseUrl() {
            return url == null || url.isBlank() ? "https://maven.fabricmc.net/" : url;
        }

        /** group:artifact:version[:classifier] → путь в maven-репозитории. */
        public String mavenPath() {
            String[] parts = name.split(":");
            if (parts.length < 3) {
                throw new IllegalArgumentException("Непонятные координаты библиотеки: " + name);
            }
            String path = parts[0].replace('.', '/') + "/" + parts[1] + "/" + parts[2] + "/"
                    + parts[1] + "-" + parts[2];
            if (parts.length >= 4) {
                path += "-" + parts[3];
            }
            return path + ".jar";
        }

        public String downloadUrl() {
            return baseUrl() + mavenPath();
        }
    }

    public static FabricProfile parse(String body) {
        JsonObject root = Json.parse(body);
        List<Library> libraries = new ArrayList<>();
        JsonArray array = root.has("libraries") && root.get("libraries").isJsonArray()
                ? root.getAsJsonArray("libraries") : new JsonArray();
        for (JsonElement element : array) {
            JsonObject library = element.getAsJsonObject();
            libraries.add(new Library(
                    Json.requiredString(library, "name"),
                    Json.string(library, "url"),
                    library.has("natives") && library.get("natives").isJsonObject()));
        }
        return new FabricProfile(
                Json.string(root, "id"),
                Json.string(root, "inheritsFrom"),
                Json.string(root, "mainClass"),
                Json.string(root, "launcherMainClass"),
                List.copyOf(libraries));
    }

    public String launchMainClass() {
        return launcherMainClass != null && !launcherMainClass.isBlank() ? launcherMainClass : DEFAULT_LAUNCHER;
    }
}

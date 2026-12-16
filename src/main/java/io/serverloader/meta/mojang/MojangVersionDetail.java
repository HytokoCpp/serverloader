package io.serverloader.meta.mojang;

import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import java.util.Optional;

/** Разбор json конкретной версии Minecraft: где лежит server.jar и какая нужна Java. */
public record MojangVersionDetail(String id, String serverUrl, String serverSha1, long serverSize,
                                  Integer javaMajor) {

    public static MojangVersionDetail parse(String body) {
        JsonObject root = Json.parse(body);
        JsonObject downloads = root.getAsJsonObject("downloads");
        if (downloads == null || !downloads.has("server") || downloads.get("server").isJsonNull()) {
            throw new ServerLoaderException("У версии " + Json.string(root, "id")
                    + " нет серверного jar (обычно так у старых снапшотов)");
        }
        JsonObject server = downloads.getAsJsonObject("server");
        String url = Json.requiredString(server, "url");
        String sha1 = Json.string(server, "sha1");
        if (sha1 == null) {
            throw new ServerLoaderException("Mojang не отдал sha1 для серверного jar версии " + Json.string(root, "id"));
        }
        Integer javaMajor = Optional.ofNullable(root.get("javaVersion"))
                .filter(element -> !element.isJsonNull())
                .map(element -> element.getAsJsonObject())
                .map(javaVersion -> Json.intValue(javaVersion, "majorVersion", 0))
                .filter(major -> major > 0)
                .orElse(null);
        long size = server.has("size") ? server.get("size").getAsLong() : -1L;
        return new MojangVersionDetail(Json.string(root, "id"), url, sha1, size, javaMajor);
    }
}

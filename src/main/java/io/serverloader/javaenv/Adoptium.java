package io.serverloader.javaenv;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.net.Http;
import io.serverloader.util.Json;
import java.util.Locale;

/**
 * Adoptium API (Eclipse Temurin): единственный официальный источник JDK без авторизации.
 * {@code https://api.adoptium.net/v3/assets/latest/{feature}/hotspot?os=&architecture=&image_type=jdk}
 */
public final class Adoptium {

    private static final String API = "https://api.adoptium.net/v3/assets/latest/%d/hotspot"
            + "?os=%s&architecture=%s&image_type=jdk&vendor=eclipse";

    private final Http http;

    public Adoptium(Http http) {
        this.http = http;
    }

    public record Release(int feature, String releaseName, String fileName, String url, String sha256, long size) {
    }

    public record Platform(String os, String architecture) {

        public static Platform current() {
            String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String os = osName.contains("win") ? "windows" : osName.contains("mac") || osName.contains("darwin") ? "mac" : "linux";
            String archName = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
            String architecture = archName.contains("aarch64") || archName.contains("arm64") ? "aarch64"
                    : archName.contains("x86_64") || archName.contains("amd64") ? "x64" : archName;
            return new Platform(os, architecture);
        }
    }

    public Release latest(int feature) {
        return latest(feature, Platform.current());
    }

    public Release latest(int feature, Platform platform) {
        String url = String.format(Locale.ROOT, API, feature, platform.os(), platform.architecture());
        String body = http.getString(url);
        JsonArray assets = Json.parseAny(body).getAsJsonArray();
        if (assets.isEmpty()) {
            throw new ServerLoaderException("Adoptium не предлагает JDK " + feature
                    + " для " + platform.os() + "/" + platform.architecture());
        }
        JsonObject asset = assets.get(0).getAsJsonObject();
        JsonObject binary = asset.getAsJsonObject("binary");
        JsonObject pkg = binary.getAsJsonObject("package");
        String link = Json.requiredString(pkg, "link");
        String checksum = Json.string(pkg, "checksum");
        if (checksum == null || checksum.isBlank()) {
            throw new ServerLoaderException("Adoptium не отдал контрольную сумму для JDK " + feature);
        }
        return new Release(
                feature,
                Json.string(asset, "release_name"),
                Json.requiredString(pkg, "name"),
                link,
                checksum,
                pkg.has("size") ? pkg.get("size").getAsLong() : -1L);
    }

    /** Разбор ответа вынесен для тестов: тот же JSON, но без сети. */
    public static Release parseLatest(String body) {
        JsonArray assets = Json.parseAny(body).getAsJsonArray();
        if (assets.isEmpty()) {
            throw new ServerLoaderException("Adoptium вернул пустой список сборок");
        }
        JsonObject asset = assets.get(0).getAsJsonObject();
        JsonObject pkg = asset.getAsJsonObject("binary").getAsJsonObject("package");
        JsonElement size = pkg.get("size");
        return new Release(
                0,
                Json.string(asset, "release_name"),
                Json.requiredString(pkg, "name"),
                Json.requiredString(pkg, "link"),
                Json.requiredString(pkg, "checksum"),
                size == null || size.isJsonNull() ? -1L : size.getAsLong());
    }
}

package io.serverloader.meta.fabric;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.util.Json;
import io.serverloader.util.Versions;
import java.util.ArrayList;
import java.util.List;

/** Разбор meta.fabricmc.net: стабильные версии игры и версии загрузчика под конкретную версию. */
public final class FabricMeta {

    private FabricMeta() {
    }

    public static List<String> parseGameVersions(String body) {
        JsonArray array = Json.parseAny(body).getAsJsonArray();
        List<String> versions = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject entry = element.getAsJsonObject();
            if (Json.boolValue(entry, "stable", false)) {
                versions.add(Json.requiredString(entry, "version"));
            }
        }
        return List.copyOf(versions);
    }

    public static List<String> parseLoaderVersions(String body) {
        JsonArray array = Json.parseAny(body).getAsJsonArray();
        List<String> versions = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject loader = element.getAsJsonObject().getAsJsonObject("loader");
            if (loader != null && Json.boolValue(loader, "stable", true)) {
                versions.add(Json.requiredString(loader, "version"));
            }
        }
        versions.sort(FabricMeta::compareLoaders);
        return List.copyOf(versions);
    }

    /**
     * Quilt отдаёт загрузчики в произвольном порядке и без поля stable, поэтому стабильные
     * (без beta/alpha/rc) идут первыми, а внутри группы — от новых к старым.
     */
    static int compareLoaders(String left, String right) {
        boolean leftStable = Versions.isStable(left);
        boolean rightStable = Versions.isStable(right);
        if (leftStable != rightStable) {
            return leftStable ? -1 : 1;
        }
        return -Versions.compare(left, right);
    }

    /** maven-metadata.xml инсталлятора: берём {@code <release>}, иначе последний {@code <version>}. */
    public static String parseInstallerVersion(String metadataXml) {
        String release = tagValue(metadataXml, "release");
        if (release != null && !release.isBlank()) {
            return release;
        }
        int lastStart = metadataXml.lastIndexOf("<version>");
        if (lastStart < 0) {
            throw new IllegalArgumentException("В maven-metadata.xml нет версий инсталлятора");
        }
        int end = metadataXml.indexOf("</version>", lastStart);
        return metadataXml.substring(lastStart + "<version>".length(), end).trim();
    }

    private static String tagValue(String xml, String tag) {
        int start = xml.indexOf("<" + tag + ">");
        if (start < 0) {
            return null;
        }
        int end = xml.indexOf("</" + tag + ">", start);
        return end < 0 ? null : xml.substring(start + tag.length() + 2, end).trim();
    }
}

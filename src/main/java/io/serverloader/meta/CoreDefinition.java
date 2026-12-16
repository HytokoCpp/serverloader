package io.serverloader.meta;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Запись каталога ядер: всё, что нужно провайдеру, чтобы перечислить версии и скачать jar.
 * Это данные, не код — новое ядро добавляется файлом {@code cores/<id>.json}.
 *
 * @param sourceType как устроен источник (mojang, papermc-v3, github-releases, jenkins, ...)
 * @param source     параметры источника: api, project, repo, base и т.п.
 * @param versions   откуда брать версии и билды
 * @param artifact   шаблон URL артефакта и правило выбора файла
 * @param checksum   алгоритм и где искать сумму
 * @param java       требование к Java: привязано к версии игры, прокси или фиксировано
 * @param noGui      добавлять ли аргумент nogui (прокси его не понимает)
 * @param install    что делать с артефактом: положить как jar или прогнать инсталлятор
 */
public record CoreDefinition(
        String id,
        String name,
        String family,
        SourceType sourceType,
        Map<String, String> source,
        VersionsSpec versions,
        ArtifactSpec artifact,
        ChecksumSpec checksum,
        JavaSpec javaRequirement,
        boolean noGui,
        InstallKind install,
        String notes,
        String docs) {

    public CoreDefinition {
        if (id == null || id.isBlank()) {
            throw new ServerLoaderException("В записи каталога нет id");
        }
        if (!id.matches("[a-z0-9][a-z0-9-]*")) {
            throw new ServerLoaderException("id ядра должен быть в kebab-case: " + id);
        }
        name = name == null || name.isBlank() ? id : name;
        family = family == null || family.isBlank() ? "other" : family;
        source = source == null ? Map.of() : Map.copyOf(source);
        if (sourceType == null) {
            throw new ServerLoaderException("В записи '" + id + "' нет sourceType");
        }
        if (versions == null) {
            throw new ServerLoaderException("В записи '" + id + "' нет блока versions");
        }
        if (artifact == null || artifact.template() == null || artifact.template().isBlank()) {
            throw new ServerLoaderException("В записи '" + id + "' нет artifact.template");
        }
        checksum = checksum == null ? ChecksumSpec.NONE : checksum;
        javaRequirement = javaRequirement == null ? JavaSpec.MINECRAFT : javaRequirement;
        install = install == null ? InstallKind.JAR : install;
    }

    public boolean requiresBuild() {
        return sourceType == SourceType.BUILD_TOOLS;
    }

    public static CoreDefinition parse(JsonObject json) {
        Map<String, String> source = new LinkedHashMap<>();
        if (json.has("source") && json.get("source").isJsonObject()) {
            JsonObject sourceJson = json.getAsJsonObject("source");
            for (String key : sourceJson.keySet()) {
                JsonElement value = sourceJson.get(key);
                if (value.isJsonPrimitive()) {
                    source.put(key, value.getAsString());
                }
            }
        }
        return new CoreDefinition(
                Json.string(json, "id"),
                Json.string(json, "name"),
                Json.string(json, "family"),
                SourceType.require(Json.string(json, "sourceType")),
                source,
                VersionsSpec.parse(json.has("versions") && json.get("versions").isJsonObject()
                        ? json.getAsJsonObject("versions") : null),
                ArtifactSpec.parse(json.has("artifact") && json.get("artifact").isJsonObject()
                        ? json.getAsJsonObject("artifact") : null),
                ChecksumSpec.parse(json.has("checksum") && json.get("checksum").isJsonObject()
                        ? json.getAsJsonObject("checksum") : null),
                JavaSpec.parse(json.has("java") ? json.get("java") : null),
                Json.boolValue(json, "noGui", true),
                json.has("install") ? InstallKind.valueOf(Json.string(json, "install").toUpperCase(java.util.Locale.ROOT))
                        : InstallKind.JAR,
                Json.string(json, "notes"),
                Json.string(json, "docs"));
    }

    /** Откуда берутся версии: URL со списком, шаблон запроса билдов или готовый список job-ов Jenkins. */
    public record VersionsSpec(String url, String template, Map<String, String> jobs,
                               String path, String stripPrefix, String versionRegex) {

        static VersionsSpec parse(JsonObject json) {
            if (json == null) {
                return new VersionsSpec(null, null, Map.of(), "versions", null, null);
            }
            Map<String, String> jobs = new LinkedHashMap<>();
            if (json.has("jobs") && json.get("jobs").isJsonObject()) {
                JsonObject jobsJson = json.getAsJsonObject("jobs");
                for (String key : jobsJson.keySet()) {
                    jobs.put(key, jobsJson.get(key).getAsString());
                }
            }
            return new VersionsSpec(
                    Json.string(json, "url"),
                    Json.string(json, "template"),
                    jobs,
                    Json.string(json, "path") == null ? "versions" : Json.string(json, "path"),
                    Json.string(json, "stripPrefix"),
                    Json.string(json, "versionRegex"));
        }
    }

    /**
     * @param template   шаблон URL с {version}, {build}, {file}, {url} и полями источника
     * @param assetRegex регулярное выражение для выбора файла среди ассетов/артефактов
     * @param asset      ключ файла в ответе API (например server:default у PaperMC)
     * @param fileName   имя файла, если оно задано каталогом
     */
    public record ArtifactSpec(String template, String assetRegex, String asset, String fileName) {

        static ArtifactSpec parse(JsonObject json) {
            if (json == null) {
                return null;
            }
            return new ArtifactSpec(
                    Json.string(json, "template"),
                    Json.string(json, "assetRegex"),
                    Json.string(json, "asset"),
                    Json.string(json, "fileName"));
        }
    }

    /**
     * @param where    response (в ответе API), sidecar (файл рядом с артефактом), none (источник не даёт сумм)
     * @param suffix   суффикс sidecar-файла, например .sha256
     * @param template шаблон URL файла с суммой, если он не рядом с артефактом
     */
    public record ChecksumSpec(String algo, Where where, String suffix, String template) {

        public static final ChecksumSpec NONE = new ChecksumSpec("none", Where.NONE, null, null);

        public enum Where {
            RESPONSE, SIDECAR, NONE
        }

        static ChecksumSpec parse(JsonObject json) {
            if (json == null) {
                return NONE;
            }
            String algo = Json.string(json, "algo");
            String where = Json.string(json, "where");
            Where parsed = where == null ? Where.NONE
                    : switch (where.toLowerCase(java.util.Locale.ROOT)) {
                        case "response", "api" -> Where.RESPONSE;
                        case "sidecar", "file", "next-to-file" -> Where.SIDECAR;
                        default -> Where.NONE;
                    };
            return new ChecksumSpec(algo == null ? "none" : algo, parsed,
                    Json.string(json, "suffix"), Json.string(json, "template"));
        }

        public boolean enabled() {
            return where != Where.NONE && algo != null && !"none".equalsIgnoreCase(algo);
        }
    }

    /**
     * @param mode  minecraft (таблица по версии игры), proxy (правила прокси), fixed (число из каталога)
     * @param major версия для fixed
     */
    public record JavaSpec(String mode, Integer major) {

        public static final JavaSpec MINECRAFT = new JavaSpec("minecraft", null);

        static JavaSpec parse(JsonElement element) {
            if (element == null || element.isJsonNull()) {
                return MINECRAFT;
            }
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
                return new JavaSpec("fixed", element.getAsInt());
            }
            String value = element.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
            if (value.matches("\\d+")) {
                return new JavaSpec("fixed", Integer.parseInt(value));
            }
            return new JavaSpec(value, null);
        }

        public int resolve(String version) {
            return switch (mode) {
                case "fixed" -> major == null ? JavaRequirement.NEWEST_KNOWN : major;
                case "proxy" -> JavaRequirement.forProxy(version);
                default -> JavaRequirement.forMinecraft(version);
            };
        }
    }
}

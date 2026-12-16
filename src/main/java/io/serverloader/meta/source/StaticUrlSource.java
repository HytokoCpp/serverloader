package io.serverloader.meta.source;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.net.Http;
import io.serverloader.util.Checksum;
import io.serverloader.util.Json;
import io.serverloader.util.Versions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Прямые ссылки: список версий приходит JSON-ом по известному адресу, jar собирается из шаблона
 * URL. Для старых и нишевых ядер, у которых нет API, но есть стабильная раздача файлов.
 */
public final class StaticUrlSource implements CoreProvider {

    private final CoreDefinition definition;
    private final Http http;

    public StaticUrlSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        String body = http.getString(definition.versions().url());
        List<String> versions = parseVersions(body, definition.versions().path());
        return versions.stream().filter(Versions::isStable).toList();
    }

    @Override
    public List<String> listBuilds(String version) {
        return List.of();
    }

    @Override
    public boolean supportsBuilds() {
        return false;
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        String newest = latestVersion();
        if (!listVersions().contains(version)) {
            throw new ServerLoaderException("У " + definition.name() + " нет версии " + version
                    + " (последняя: " + newest + ")");
        }
        Map<String, String> variables = new HashMap<>(definition.source());
        variables.put("version", version);
        variables.put("build", build == null ? "" : build);
        variables.put("id", definition.id());
        String url = Templates.expand(definition.artifact().template(), variables);
        String fileName = definition.artifact().fileName() != null
                ? Templates.expand(definition.artifact().fileName(), variables)
                : definition.id() + "-" + version + ".jar";
        return new CoreArtifact(version, build, url, sidecarChecksum(url),
                fileName, definition.javaRequirement().resolve(version), InstallKind.JAR);
    }

    private Checksum sidecarChecksum(String url) {
        if (!definition.checksum().enabled()) {
            return null;
        }
        String suffix = definition.checksum().suffix() == null ? ".sha256" : definition.checksum().suffix();
        String body = http.getString(url + suffix).trim();
        String value = body.split("\\s+")[0];
        if (value.length() < 32) {
            throw new ServerLoaderException("Не удалось прочитать контрольную сумму для " + url);
        }
        return new Checksum(Checksum.Algorithm.fromId(definition.checksum().algo()), value);
    }

    public static List<String> parseVersions(String body, String path) {
        JsonElement element = Json.parseAny(body);
        for (String segment : path.split("\\.")) {
            if (!element.isJsonObject() || !element.getAsJsonObject().has(segment)) {
                throw new ServerLoaderException("В ответе источника нет поля '" + path + "' со списком версий");
            }
            element = element.getAsJsonObject().get(segment);
        }
        if (!element.isJsonArray()) {
            throw new ServerLoaderException("Поле '" + path + "' должно быть массивом версий");
        }
        List<String> versions = new ArrayList<>();
        for (JsonElement item : element.getAsJsonArray()) {
            if (item.isJsonPrimitive()) {
                versions.add(item.getAsString());
            } else if (item.isJsonObject()) {
                JsonObject object = item.getAsJsonObject();
                String version = Json.string(object, "version");
                versions.add(version != null ? version : Json.requiredString(object, "id"));
            }
        }
        if (versions.isEmpty()) {
            throw new ServerLoaderException("Источник не отдал ни одной версии по пути '" + path + "'");
        }
        versions.sort((left, right) -> Versions.compare(right, left));
        return List.copyOf(versions);
    }
}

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
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Гибриды Mohist и Youer: один адаптер на всех. api.mohistmc.com отдаёт список версий,
 * билды с sha256 и готовый файл по {@code /project/{project}/{version}/builds/{build}/download}.
 * Старый api.mohistmc.com/api/v2 отключён.
 */
public final class MohistSource implements CoreProvider {

    private final CoreDefinition definition;
    private final Http http;

    public MohistSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    public record Build(int id, String sha256, String date) {
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        String url = api() + "/project/" + project() + "/versions";
        JsonElement root = Json.parseAny(http.getString(url));
        List<String> versions = new ArrayList<>();
        for (JsonElement element : root.isJsonArray() ? root.getAsJsonArray() : new JsonArray()) {
            if (element.isJsonObject()) {
                versions.add(Json.requiredString(element.getAsJsonObject(), "name"));
            }
        }
        if (versions.isEmpty()) {
            throw new ServerLoaderException("Mohist API не отдал версий для " + project());
        }
        versions.sort((left, right) -> Versions.compare(right, left));
        return List.copyOf(versions);
    }

    /** У части версий в списке нет ни одного билда — тогда берём следующую версию. */
    @Override
    public String latestVersion() {
        int checked = 0;
        for (String version : listVersions()) {
            if (checked++ >= 10) {
                break;
            }
            try {
                if (!builds(version).isEmpty()) {
                    return version;
                }
            } catch (RuntimeException ignored) {
                // у этой версии нет билдов — пробуем следующую
            }
        }
        return CoreProvider.super.latestVersion();
    }

    @Override
    public List<String> listBuilds(String version) {
        return builds(version).stream().map(build -> Integer.toString(build.id())).toList();
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        List<Build> builds = builds(version);
        Build chosen = build == null || build.isBlank()
                ? builds.getFirst()
                : builds.stream().filter(candidate -> Integer.toString(candidate.id()).equals(build.trim()))
                        .findFirst()
                        .orElseThrow(() -> new ServerLoaderException("Билд " + build + " не найден у "
                                + definition.name() + ". Последний: " + builds.getFirst().id()));
        Map<String, String> variables = new HashMap<>(definition.source());
        variables.put("api", api());
        variables.put("project", project());
        variables.put("version", version);
        variables.put("build", Integer.toString(chosen.id()));
        String url = Templates.expand(definition.artifact().template(), variables);
        String fileName = definition.artifact().fileName() != null
                ? Templates.expand(definition.artifact().fileName(), variables)
                : definition.id() + "-" + version + "-" + chosen.id() + ".jar";
        Checksum checksum = chosen.sha256() == null || chosen.sha256().isBlank()
                ? null : Checksum.sha256(chosen.sha256());
        return new CoreArtifact(version, Integer.toString(chosen.id()), url, checksum, fileName,
                definition.javaRequirement().resolve(version), InstallKind.JAR);
    }

    public static List<Build> parseBuilds(String body) {
        JsonElement root = Json.parseAny(body);
        List<Build> builds = new ArrayList<>();
        for (JsonElement element : root.isJsonArray() ? root.getAsJsonArray() : new JsonArray()) {
            JsonObject build = element.getAsJsonObject();
            builds.add(new Build(Json.intValue(build, "id", -1), Json.string(build, "file_sha256"),
                    Json.string(build, "build_date")));
        }
        builds.sort(Comparator.comparingInt(Build::id).reversed());
        return List.copyOf(builds);
    }

    private List<Build> builds(String version) {
        List<Build> builds = parseBuilds(http.getString(api() + "/project/" + project() + "/" + version + "/builds"));
        if (builds.isEmpty()) {
            throw new ServerLoaderException("У " + definition.name() + " " + version + " нет билдов");
        }
        return builds;
    }

    private String api() {
        String api = definition.source().get("api");
        return api == null ? "https://api.mohistmc.com" : api.replaceAll("/+$", "");
    }

    private String project() {
        return Optional.ofNullable(definition.source().get("project")).orElse(definition.id());
    }
}

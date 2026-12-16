package io.serverloader.meta.source;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.meta.paper.PaperBuilds;
import io.serverloader.net.Http;
import io.serverloader.util.Checksum;
import io.serverloader.util.Json;
import io.serverloader.util.Versions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Paper, Velocity, Folia, Waterfall, Travertine: один и тот же PaperMC v3 API.
 * Отличаются только project и ключ файла в ответе (server:default или application),
 * поэтому каждое ядро — одна запись каталога, без своего кода.
 */
public final class PaperMcV3Source implements CoreProvider {

    private final CoreDefinition definition;
    private final Http http;

    public PaperMcV3Source(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    private record Entry(int id, String channel, JsonObject download) {

        boolean stable() {
            return channel == null || channel.isBlank() || "STABLE".equalsIgnoreCase(channel);
        }
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        String body = http.getString(definition.versions().url());
        return PaperBuilds.parseVersions(body).stream().filter(Versions::isStable).toList();
    }

    @Override
    public List<String> listBuilds(String version) {
        return entries(version).stream().map(entry -> Integer.toString(entry.id())).toList();
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        Entry chosen = choose(entries(version), build);
        String assetKey = definition.artifact().asset() == null ? "server:default" : definition.artifact().asset();
        JsonObject download = chosen.download();
        String url = Templates.expand(definition.artifact().template(), Map.of(
                "url", Json.requiredString(download, "url"),
                "version", version,
                "build", Integer.toString(chosen.id()),
                "file", Json.requiredString(download, "name")));
        JsonObject checksums = download.getAsJsonObject("checksums");
        String sha256 = checksums == null ? null : Json.string(checksums, "sha256");
        return new CoreArtifact(version, Integer.toString(chosen.id()), url,
                sha256 == null ? null : Checksum.sha256(sha256),
                Json.requiredString(download, "name"),
                definition.javaRequirement().resolve(version),
                InstallKind.JAR);
    }

    private List<Entry> entries(String version) {
        Map<String, String> variables = new HashMap<>(definition.source());
        variables.put("version", version);
        String template = definition.versions().template() != null
                ? definition.versions().template()
                : definition.versions().url() + "/versions/{version}/builds";
        JsonElement root = Json.parseAny(http.getString(Templates.expand(template, variables)));
        if (!root.isJsonArray()) {
            throw new ServerLoaderException(definition.name() + ": API вернуло не список билдов");
        }
        String assetKey = definition.artifact().asset() == null ? "server:default" : definition.artifact().asset();
        List<Entry> entries = new ArrayList<>();
        for (JsonElement element : root.getAsJsonArray()) {
            JsonObject build = element.getAsJsonObject();
            JsonObject downloads = build.getAsJsonObject("downloads");
            if (downloads == null || !downloads.has(assetKey)) {
                continue;
            }
            entries.add(new Entry(Json.intValue(build, "id", -1),
                    Json.string(build, "channel"),
                    downloads.getAsJsonObject(assetKey)));
        }
        if (entries.isEmpty()) {
            throw new ServerLoaderException("У " + definition.name() + " " + version
                    + " нет билдов с файлом '" + assetKey + "'");
        }
        entries.sort(Comparator.comparingInt(Entry::id).reversed());
        return entries;
    }

    private Entry choose(List<Entry> entries, String requested) {
        if (requested != null && !requested.isBlank()) {
            int id;
            try {
                id = Integer.parseInt(requested.trim());
            } catch (NumberFormatException e) {
                throw new ServerLoaderException("Номер билда ожидается числом, получено: " + requested);
            }
            return entries.stream().filter(entry -> entry.id() == id).findFirst()
                    .orElseThrow(() -> new ServerLoaderException("Билд " + id + " не найден. Последний: "
                            + entries.getFirst().id()));
        }
        return entries.stream().filter(Entry::stable).findFirst().orElse(entries.getFirst());
    }
}

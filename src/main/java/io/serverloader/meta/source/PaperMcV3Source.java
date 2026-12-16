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
import java.util.Locale;
import java.util.Map;

/**
 * Paper, Velocity, Folia, Waterfall, Travertine: один и тот же PaperMC v3 API.
 * Отличаются project и ключом файла в ответе (server:default или application), поэтому
 * каждое ядро — одна запись каталога. По умолчанию берутся только STABLE-сборки:
 * у свежей версии игры часто есть лишь ALPHA, и подставлять её молча нельзя.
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
        return entries(version, channel(null)).stream().map(entry -> Integer.toString(entry.id())).toList();
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        return resolve(version, build, null);
    }

    @Override
    public CoreArtifact resolve(String version, String build, String requestedChannel) {
        Entry chosen = choose(entries(version, channel(requestedChannel)), build);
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

    /** «latest» — первая версия, у которой есть сборка нужного канала. */
    @Override
    public String latestVersion() {
        String requested = channel(null);
        int checked = 0;
        for (String version : listVersions()) {
            if (checked++ >= 12) {
                break;
            }
            try {
                entries(version, requested);
                return version;
            } catch (RuntimeException ignored) {
                // у этой версии нет сборок канала — берём следующую
            }
        }
        return CoreProvider.super.latestVersion();
    }

    private String channel(String requested) {
        if (requested != null && !requested.isBlank()) {
            return requested.trim().toUpperCase(Locale.ROOT);
        }
        String fromCatalog = definition.versions().channel();
        return fromCatalog == null || fromCatalog.isBlank()
                ? "STABLE" : fromCatalog.toUpperCase(Locale.ROOT);
    }

    private List<Entry> entries(String version, String channel) {
        Map<String, String> variables = new HashMap<>(definition.source());
        variables.put("version", version);
        String template = definition.versions().template() != null
                ? definition.versions().template()
                : definition.versions().url() + "/versions/{version}/builds";
        String url = Templates.expand(template, variables);
        if (channel != null && !channel.isBlank() && !"ANY".equalsIgnoreCase(channel)) {
            url = url + (url.contains("?") ? "&" : "?") + "channel=" + channel;
        }
        JsonElement root = Json.parseAny(http.getString(url));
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
            entries.add(new Entry(Json.intValue(build, "id", -1), Json.string(build, "channel"),
                    downloads.getAsJsonObject(assetKey)));
        }
        if (entries.isEmpty()) {
            throw new ServerLoaderException("У " + definition.name() + " " + version
                    + " нет билдов с файлом '" + assetKey + "' в канале " + channel
                    + "\nДругой канал: serverloader create ... --channel alpha");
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

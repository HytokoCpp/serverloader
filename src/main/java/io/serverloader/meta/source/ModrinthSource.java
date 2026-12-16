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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ядра, которые раздаются только через Modrinth (например Cardboard): список версий — это версии
 * проекта, у каждой файл с sha1/sha512 из {@code files[].hashes}.
 */
public final class ModrinthSource implements CoreProvider {

    private final CoreDefinition definition;
    private final Http http;
    private List<Version> versions;

    public ModrinthSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    public record FileEntry(String fileName, String url, String sha1, String sha512) {
    }

    public record Version(String id, String number, String gameVersion, List<FileEntry> files) {
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        Map<String, String> seen = new LinkedHashMap<>();
        for (Version version : versions()) {
            seen.putIfAbsent(version.gameVersion(), version.id());
        }
        return List.copyOf(seen.keySet());
    }

    @Override
    public List<String> listBuilds(String version) {
        return versions().stream()
                .filter(candidate -> candidate.gameVersion().equals(version))
                .map(Version::number)
                .toList();
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        List<Version> matching = versions().stream()
                .filter(candidate -> candidate.gameVersion().equals(version))
                .toList();
        if (matching.isEmpty()) {
            throw new ServerLoaderException("У " + definition.name() + " нет версии " + version);
        }
        Version chosen = build == null || build.isBlank()
                ? matching.getFirst()
                : matching.stream().filter(candidate -> candidate.number().equals(build.trim()))
                        .findFirst()
                        .orElseThrow(() -> new ServerLoaderException("У " + definition.name() + " " + version
                                + " нет сборки '" + build + "'"));
        FileEntry file = chosen.files().getFirst();
        Checksum checksum;
        if (definition.checksum().algo().equalsIgnoreCase("sha512") && file.sha512() != null) {
            checksum = new Checksum(Checksum.Algorithm.SHA512, file.sha512());
        } else {
            checksum = file.sha1() == null ? null : Checksum.sha1(file.sha1());
        }
        return new CoreArtifact(version, chosen.number(), file.url(), checksum, file.fileName(),
                definition.javaRequirement().resolve(version), InstallKind.JAR);
    }

    public List<Version> versions() {
        if (versions == null) {
            versions = parseVersions(http.getString(definition.versions().url()));
        }
        return versions;
    }

    public static List<Version> parseVersions(String body) {
        JsonElement root = Json.parseAny(body);
        if (!root.isJsonArray()) {
            throw new ServerLoaderException("Modrinth вернул не список версий");
        }
        List<Version> versions = new ArrayList<>();
        for (JsonElement element : root.getAsJsonArray()) {
            JsonObject version = element.getAsJsonObject();
            List<String> gameVersions = new ArrayList<>();
            if (version.has("game_versions") && version.get("game_versions").isJsonArray()) {
                for (JsonElement gameVersion : version.getAsJsonArray("game_versions")) {
                    gameVersions.add(gameVersion.getAsString());
                }
            }
            List<FileEntry> files = new ArrayList<>();
            JsonArray filesJson = version.has("files") ? version.getAsJsonArray("files") : new JsonArray();
            for (JsonElement fileElement : filesJson) {
                JsonObject file = fileElement.getAsJsonObject();
                JsonObject hashes = file.has("hashes") ? file.getAsJsonObject("hashes") : new JsonObject();
                files.add(new FileEntry(Json.requiredString(file, "filename"), Json.requiredString(file, "url"),
                        Json.string(hashes, "sha1"), Json.string(hashes, "sha512")));
            }
            if (files.isEmpty()) {
                continue;
            }
            versions.add(new Version(Json.requiredString(version, "id"), Json.requiredString(version, "version_number"),
                    gameVersions.isEmpty() ? version.get("version_number").getAsString() : gameVersions.getFirst(),
                    List.copyOf(files)));
        }
        if (versions.isEmpty()) {
            throw new ServerLoaderException("Modrinth не отдал версий с файлами");
        }
        return List.copyOf(versions);
    }
}

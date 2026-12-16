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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ядра, которые раздают готовый jar через GitHub releases (Leaf, Gale и подобные).
 * Версия берётся из тега (с необязательным префиксом и regex), файл выбирается по regex,
 * контрольная сумма — соседним ассетом вроде {@code .sha256}, если он есть.
 */
public final class GithubReleasesSource implements CoreProvider {

    private final CoreDefinition definition;
    private final Http http;
    private List<Release> releases;

    public GithubReleasesSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    public record Asset(String name, String url, long size) {
    }

    public record Release(String tag, String version, boolean prerelease, String publishedAt, List<Asset> assets) {

        public String preferredTag() {
            return tag;
        }
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        Map<String, String> seen = new LinkedHashMap<>();
        for (Release release : releases()) {
            seen.putIfAbsent(release.version(), release.tag());
        }
        return List.copyOf(seen.keySet());
    }

    @Override
    public List<String> listBuilds(String version) {
        return releases().stream()
                .filter(release -> release.version().equals(version))
                .map(Release::preferredTag)
                .toList();
    }

    @Override
    public boolean supportsBuilds() {
        return true;
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        List<Release> matching = releases().stream()
                .filter(release -> release.version().equals(version))
                .toList();
        if (matching.isEmpty()) {
            throw new ServerLoaderException("У " + definition.name() + " нет версии " + version
                    + ". Последние: " + String.join(", ", listVersions().subList(0, Math.min(5, listVersions().size()))));
        }
        Release release = build == null || build.isBlank()
                ? matching.getFirst()
                : matching.stream()
                        .filter(candidate -> candidate.tag().equalsIgnoreCase(build.trim()))
                        .findFirst()
                        .orElseThrow(() -> new ServerLoaderException("У " + definition.name() + " " + version
                                + " нет сборки '" + build + "'. Доступны: "
                                + String.join(", ", listBuilds(version))));

        List<String> names = release.assets().stream().map(Asset::name).toList();
        String assetName = Templates.pick(names, definition.artifact().assetRegex(), "файлами релиза " + release.tag());
        Asset asset = release.assets().stream()
                .filter(candidate -> candidate.name().equals(assetName))
                .findFirst()
                .orElseThrow(() -> new ServerLoaderException("Ассет " + assetName + " исчез из ответа GitHub"));

        Map<String, String> variables = new HashMap<>(definition.source());
        variables.put("version", version);
        variables.put("build", release.tag());
        variables.put("tag", release.tag());
        variables.put("file", asset.name());
        variables.put("url", asset.url());
        String url = Templates.expand(definition.artifact().template(), variables);
        return new CoreArtifact(version, release.tag(), url, sidecarChecksum(release, asset),
                asset.name(), definition.javaRequirement().resolve(version), InstallKind.JAR);
    }

    /** Разбор тела sha256/sha1-файла: берём первый hex нужной длины. */
    public static String parseChecksumBody(String body) {
        Matcher matcher = Pattern.compile("([0-9a-fA-F]{32,64})").matcher(body);
        if (!matcher.find()) {
            throw new ServerLoaderException("Файл с контрольной суммой не содержит её: "
                    + body.substring(0, Math.min(40, body.length())));
        }
        return matcher.group(1).toLowerCase(Locale.ROOT);
    }

    private Checksum sidecarChecksum(Release release, Asset asset) {
        if (!definition.checksum().enabled()) {
            return null;
        }
        String suffix = definition.checksum().suffix() == null ? ".sha256" : definition.checksum().suffix();
        Asset sidecar = release.assets().stream()
                .filter(candidate -> candidate.name().equals(asset.name() + suffix))
                .findFirst()
                .orElse(null);
        if (sidecar == null) {
            return null;
        }
        String body = http.getString(sidecar.url());
        return new Checksum(Checksum.Algorithm.fromId(definition.checksum().algo()), parseChecksumBody(body));
    }

    public List<Release> releases() {
        if (releases == null) {
            releases = parseReleases(http.getString(definition.versions().url()), definition);
        }
        return releases;
    }

    public static List<Release> parseReleases(String body, CoreDefinition definition) {
        JsonElement root = Json.parseAny(body);
        if (!root.isJsonArray()) {
            throw new ServerLoaderException("GitHub прислал не список релизов для " + definition.id());
        }
        List<Release> parsed = new ArrayList<>();
        for (JsonElement element : root.getAsJsonArray()) {
            JsonObject release = element.getAsJsonObject();
            if (Json.boolValue(release, "draft", false)) {
                continue;
            }
            boolean includePrerelease = !"false".equalsIgnoreCase(definition.versions().prerelease());
            if (!includePrerelease && Json.boolValue(release, "prerelease", false)) {
                continue;
            }
            String tag = Json.requiredString(release, "tag_name");
            List<Asset> assets = new ArrayList<>();
            JsonArray assetsJson = release.has("assets") ? release.getAsJsonArray("assets") : new JsonArray();
            for (JsonElement assetElement : assetsJson) {
                JsonObject asset = assetElement.getAsJsonObject();
                assets.add(new Asset(Json.requiredString(asset, "name"),
                        Json.requiredString(asset, "browser_download_url"),
                        asset.has("size") ? asset.get("size").getAsLong() : -1L));
            }
            String version = "asset".equalsIgnoreCase(definition.versions().from())
                    ? versionFromAssets(assets, definition)
                    : versionFromTag(tag, definition);
            if (version == null) {
                continue;
            }
            parsed.add(new Release(tag, version, false, Json.string(release, "published_at"), List.copyOf(assets)));
        }
        if (parsed.isEmpty()) {
            throw new ServerLoaderException("У " + definition.id() + " нет релизов с готовым jar");
        }
        return List.copyOf(parsed);
    }

    /**
     * Часть проектов (Arclight, Crucible) не пишет версию игры в тег: она есть только в имени
     * ассета. Берём первый ассет, имя которого подходит под versionRegex.
     */
    static String versionFromAssets(List<Asset> assets, CoreDefinition definition) {
        String regex = definition.versions().versionRegex();
        if (regex == null || regex.isBlank()) {
            return null;
        }
        Pattern pattern = Pattern.compile(regex);
        for (Asset asset : assets) {
            Matcher matcher = pattern.matcher(asset.name());
            if (matcher.find()) {
                return matcher.groupCount() >= 1 ? matcher.group(1) : matcher.group();
            }
        }
        return null;
    }

    /** null означает «этот релиз не про версию игры» — такие пропускаются, а не ломают список. */
    static String versionFromTag(String tag, CoreDefinition definition) {
        String stripped = Templates.stripPrefix(tag, definition.versions().stripPrefix());
        String regex = definition.versions().versionRegex();
        if (regex == null || regex.isBlank()) {
            return stripped;
        }
        Matcher matcher = Pattern.compile(regex).matcher(stripped);
        return matcher.find() ? matcher.group(1) : null;
    }
}

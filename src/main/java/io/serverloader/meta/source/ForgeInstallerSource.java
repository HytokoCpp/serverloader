package io.serverloader.meta.source;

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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Forge и NeoForge: готового server.jar нет, ставится официальный инсталлятор с {@code --installServer}.
 * Список версий у Forge — promotions_slim.json (пары {@code <mc>-latest}/{@code <mc>-recommended}),
 * у NeoForge — maven-metadata.xml; номер сборки NeoForge сам содержит версию игры (26.4.0.34 → 26.4).
 */
public final class ForgeInstallerSource implements CoreProvider {

    private static final Pattern XML_VERSION = Pattern.compile("<version>([^<]+)</version>");

    private final CoreDefinition definition;
    private final Http http;
    private List<String> versions;
    private Map<String, List<String>> buildsByVersion;

    public ForgeInstallerSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    private boolean neoForge() {
        return "neoforge".equalsIgnoreCase(definition.source().get("kind"));
    }

    @Override
    public List<String> listVersions() {
        if (versions == null) {
            versions = neoForge() ? neoVersions() : forgeVersions();
        }
        return versions;
    }

    @Override
    public List<String> listBuilds(String version) {
        if (buildsByVersion == null) {
            buildsByVersion = neoForge() ? neoBuilds() : forgeBuilds();
        }
        return buildsByVersion.getOrDefault(version, List.of());
    }

    @Override
    public boolean supportsBuilds() {
        return true;
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        String chosenBuild = chooseBuild(version, build);
        Map<String, String> variables = new java.util.HashMap<>(definition.source());
        variables.put("maven", definition.source().get("maven"));
        variables.put("version", version);
        variables.put("mc", version);
        variables.put("build", chosenBuild);
        variables.put("forge", chosenBuild);
        variables.put("neoforge", chosenBuild);
        String url = Templates.expand(definition.artifact().template(), variables);
        Checksum checksum = sidecarChecksum(url);
        String fileName = definition.artifact().fileName() != null
                ? Templates.expand(definition.artifact().fileName(), variables)
                : url.substring(url.lastIndexOf('/') + 1);
        return new CoreArtifact(version, chosenBuild, url, checksum, fileName,
                definition.javaRequirement().resolve(version), definition.install());
    }

    private String chooseBuild(String version, String build) {
        List<String> builds = listBuilds(version);
        if (build != null && !build.isBlank()) {
            String requested = build.trim();
            if (builds.isEmpty() || builds.contains(requested)) {
                return requested;
            }
            throw new ServerLoaderException("У " + definition.name() + " " + version + " нет сборки " + requested
                    + ". Последние: " + String.join(", ", builds.subList(0, Math.min(5, builds.size()))));
        }
        if (!builds.isEmpty()) {
            return builds.getFirst();
        }
        if (neoForge()) {
            throw new ServerLoaderException("У NeoForge нет сборок для Minecraft " + version);
        }
        String promo = forgePromo(version);
        if (promo == null) {
            throw new ServerLoaderException("У Forge нет версии " + version
                    + ". Последние: " + String.join(", ", listVersions().subList(0,
                    Math.min(5, listVersions().size()))));
        }
        return promo;
    }

    private Map<String, String> promotions() {
        return parsePromotions(http.getString(definition.source().get("url")));
    }

    private List<String> forgeVersions() {
        return new ArrayList<>(new LinkedHashSet<>(forgeMinecraftVersions(promotions()))).stream()
                .sorted((left, right) -> Versions.compare(right, left))
                .toList();
    }

    private Map<String, List<String>> forgeBuilds() {
        String metadataUrl = definition.source().get("metadataUrl");
        List<String> maven = metadataUrl == null ? List.of()
                : parseMavenVersions(http.getString(metadataUrl));
        return groupForgeVersions(maven);
    }

    /** maven-версии вида 26.4-67.0.6 → {26.4: [67.0.6, ...]} от новых к старым. */
    static Map<String, List<String>> groupForgeVersions(List<String> mavenVersions) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (String entry : mavenVersions) {
            int dash = entry.indexOf('-');
            if (dash <= 0) {
                continue;
            }
            result.computeIfAbsent(entry.substring(0, dash), key -> new ArrayList<>())
                    .add(entry.substring(dash + 1));
        }
        for (List<String> builds : result.values()) {
            builds.sort((left, right) -> Versions.compare(right, left));
        }
        return result;
    }

    /** Сборка по умолчанию: recommended, если он есть, иначе latest. */
    private String forgePromo(String version) {
        Map<String, String> promos = promotions();
        String recommended = promos.get(version + "-recommended");
        if (recommended != null && !recommended.isBlank()) {
            return recommended;
        }
        String latest = promos.get(version + "-latest");
        return latest == null || latest.isBlank() ? null : latest;
    }

    private List<String> neoVersions() {
        List<String> result = new ArrayList<>(groupNeoVersions(neoAllVersions()).keySet());
        result.sort((left, right) -> Versions.compare(right, left));
        return List.copyOf(result);
    }

    private Map<String, List<String>> neoBuilds() {
        return groupNeoVersions(neoAllVersions());
    }

    /** Версии NeoForge → {версия игры: [сборки, ...]} от новых к старым. */
    static Map<String, List<String>> groupNeoVersions(List<String> neoVersions) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (String neo : neoVersions) {
            String mc = minecraftVersionOf(neo);
            if (mc != null) {
                result.computeIfAbsent(mc, key -> new ArrayList<>()).add(neo);
            }
        }
        for (List<String> builds : result.values()) {
            builds.sort((left, right) -> Versions.compare(right, left));
        }
        return result;
    }

    private List<String> neoAllVersions() {
        List<String> all = parseMavenVersions(http.getString(definition.source().get("url")));
        List<String> sorted = new ArrayList<>(all);
        sorted.sort((left, right) -> Versions.compare(right, left));
        return sorted;
    }

    private Checksum sidecarChecksum(String url) {
        if (!definition.checksum().enabled() || definition.checksum().suffix() == null) {
            return null;
        }
        String body = http.getString(url + definition.checksum().suffix()).trim();
        String value = body.split("\\s+")[0].toLowerCase(Locale.ROOT);
        if (value.length() < 32) {
            throw new ServerLoaderException("Не удалось прочитать контрольную сумму " + definition.id()
                    + " по адресу " + url + definition.checksum().suffix());
        }
        return new Checksum(Checksum.Algorithm.fromId(definition.checksum().algo()), value);
    }

    /** Разбор promotions_slim.json: ключи вида {@code 26.4-latest} → версия Forge. */
    public static Map<String, String> parsePromotions(String body) {
        JsonElement root = Json.parseAny(body);
        JsonObject promos = root.isJsonObject() && root.getAsJsonObject().has("promos")
                ? root.getAsJsonObject().getAsJsonObject("promos") : new JsonObject();
        Map<String, String> result = new LinkedHashMap<>();
        for (String key : promos.keySet()) {
            JsonElement value = promos.get(key);
            if (value != null && value.isJsonPrimitive()) {
                result.put(key, value.getAsString());
            }
        }
        return result;
    }

    public static List<String> forgeMinecraftVersions(Map<String, String> promos) {
        Set<String> versions = new LinkedHashSet<>();
        for (String key : promos.keySet()) {
            if (key.endsWith("-latest")) {
                versions.add(key.substring(0, key.length() - "-latest".length()));
            } else if (key.endsWith("-recommended")) {
                versions.add(key.substring(0, key.length() - "-recommended".length()));
            }
        }
        return List.copyOf(versions);
    }

    public static List<String> parseMavenVersions(String body) {
        Matcher matcher = XML_VERSION.matcher(body);
        List<String> versions = new ArrayList<>();
        while (matcher.find()) {
            versions.add(matcher.group(1).trim());
        }
        return List.copyOf(versions);
    }

    /**
     * Версия игры из версии NeoForge: последний сегмент — номер сборки лоадера, остальное — игра.
     * 21.4.161 → 1.21.4, 26.4.0.34-beta → 26.4, 26.1.2.130 → 26.1.2, 20.6.144 → 1.20.6.
     */
    public static String minecraftVersionOf(String neoforgeVersion) {
        Matcher matcher = Pattern.compile("^(\\d+(?:\\.\\d+)+)").matcher(neoforgeVersion);
        if (!matcher.find()) {
            return null;
        }
        List<String> parts = new ArrayList<>(List.of(matcher.group(1).split("\\.")));
        if (parts.size() < 3) {
            return null;
        }
        parts.remove(parts.size() - 1);
        while (parts.size() > 1 && parts.get(parts.size() - 1).equals("0")) {
            parts.remove(parts.size() - 1);
        }
        String base = String.join(".", parts);
        return parts.getFirst().equals("1") || parts.getFirst().equals("26") ? base : "1." + base;
    }
}

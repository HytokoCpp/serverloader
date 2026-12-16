package io.serverloader.meta.source;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.net.Http;
import io.serverloader.util.Checksum;
import io.serverloader.util.Versions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SpongeVanilla и подобные: раздача через maven-репозиторий. Список версий берётся из
 * {@code maven-metadata.xml}, файл — по шаблону пути, контрольная сумма — соседний {@code .sha1}.
 */
public final class SpongeMavenSource implements CoreProvider {

    private static final Pattern VERSIONS = Pattern.compile("<version>([^<]+)</version>");

    private final CoreDefinition definition;
    private final Http http;

    public SpongeMavenSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        String metadataUrl = Templates.expand(definition.versions().url(), definition.source());
        return parseMetadata(http.getString(metadataUrl), definition.id());
    }

    /** Разбор maven-metadata.xml: список версий от новых к старым, сначала по версии игры. */
    public static List<String> parseMetadata(String body, String coreId) {
        Matcher matcher = VERSIONS.matcher(body);
        List<String> versions = new ArrayList<>();
        while (matcher.find()) {
            versions.add(matcher.group(1).trim());
        }
        if (versions.isEmpty()) {
            throw new ServerLoaderException("В maven-metadata.xml ядра " + coreId + " нет версий");
        }
        versions.sort(SpongeMavenSource::compareVersions);
        return List.copyOf(versions);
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
        Map<String, String> variables = new java.util.HashMap<>(definition.source());
        variables.put("version", version);
        variables.put("id", definition.id());
        String url = Templates.expand(definition.artifact().template(), variables);
        String fileName = definition.artifact().fileName() != null
                ? Templates.expand(definition.artifact().fileName(), variables)
                : url.substring(url.lastIndexOf('/') + 1);
        return new CoreArtifact(version, null, url, sidecarChecksum(url), fileName,
                definition.javaRequirement().resolve(minecraftPart(version)), InstallKind.JAR);
    }

    private Checksum sidecarChecksum(String url) {
        if (!definition.checksum().enabled() || definition.checksum().suffix() == null) {
            return null;
        }
        String body = http.getString(url + definition.checksum().suffix()).trim();
        String value = body.split("\\s+")[0].toLowerCase(Locale.ROOT);
        if (value.length() < 32) {
            return null;
        }
        return new Checksum(Checksum.Algorithm.fromId(definition.checksum().algo()), value);
    }

    static int compareVersions(String left, String right) {
        int byGame = Versions.compare(minecraftPart(left), minecraftPart(right));
        if (byGame != 0) {
            return -byGame;
        }
        return -Integer.compare(buildNumber(left), buildNumber(right));
    }

    private static int buildNumber(String version) {
        Matcher matcher = Pattern.compile("(?i)(?:RC|build)(\\d+)").matcher(version);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    /** Версия вида {@code 26.4-22.0.0-RC2974}: для требований Java нужна часть версии игры. */
    static String minecraftPart(String version) {
        Matcher matcher = Pattern.compile("^(\\d+\\.\\d+(?:\\.\\d+)?)").matcher(version);
        return matcher.find() ? matcher.group(1) : version;
    }
}

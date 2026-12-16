package io.serverloader.meta.source;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.meta.purpur.PurpurBuilds;
import io.serverloader.net.Http;
import io.serverloader.util.Checksum;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Purpur: api.purpurmc.org/v2, контрольная сумма — md5 конкретного билда. */
public final class PurpurSource implements CoreProvider {

    private final CoreDefinition definition;
    private final Http http;

    public PurpurSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        return PurpurBuilds.parseVersions(http.getString(definition.versions().url()));
    }

    @Override
    public List<String> listBuilds(String version) {
        return PurpurBuilds.parseBuildIds(http.getString(versionUrl(version)));
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        List<String> builds = listBuilds(version);
        if (builds.isEmpty()) {
            throw new ServerLoaderException("У " + definition.name() + " " + version + " нет билдов");
        }
        String chosen = build == null || build.isBlank()
                ? builds.getFirst()
                : builds.stream().filter(id -> id.equals(build.trim())).findFirst()
                        .orElseThrow(() -> new ServerLoaderException("Билд " + build + " не найден, последний: "
                                + builds.getFirst()));
        Map<String, String> variables = variables(version);
        variables.put("build", chosen);
        String buildInfo = Templates.expand(definition.checksum().template() != null
                ? definition.checksum().template()
                : versionUrl(version) + "/{build}", variables);
        String md5 = PurpurBuilds.parseMd5(http.getString(buildInfo));
        return new CoreArtifact(version, chosen,
                Templates.expand(definition.artifact().template(), variables),
                Checksum.md5(md5),
                Templates.expand(definition.artifact().fileName() == null
                                ? definition.id() + "-" + version + "-" + chosen + ".jar"
                                : definition.artifact().fileName(),
                        variables),
                definition.javaRequirement().resolve(version),
                InstallKind.JAR);
    }

    private String versionUrl(String version) {
        Map<String, String> variables = variables(version);
        return Templates.expand(definition.versions().template() != null
                ? definition.versions().template()
                : definition.versions().url() + "/{version}", variables);
    }

    private Map<String, String> variables(String version) {
        Map<String, String> variables = new HashMap<>(definition.source());
        variables.put("version", version);
        variables.put("id", definition.id());
        return variables;
    }
}

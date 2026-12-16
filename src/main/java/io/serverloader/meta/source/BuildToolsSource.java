package io.serverloader.meta.source;

import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.meta.mojang.MojangManifest;
import io.serverloader.net.Http;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Spigot и CraftBukkit: готовых бинарников нет (DMCA), ядро собирает BuildTools прямо на машине
 * пользователя. Провайдер отдаёт только сам BuildTools.jar и версию игры; сборка — в установщике.
 */
public final class BuildToolsSource implements CoreProvider {

    private final CoreDefinition definition;
    private final Http http;

    public BuildToolsSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        if (definition.versions().url() == null) {
            return List.of();
        }
        return MojangManifest.parse(http.getString(definition.versions().url()))
                .releases().stream().map(MojangManifest.Version::id).toList();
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
        Map<String, String> variables = new HashMap<>(definition.source());
        variables.put("version", version);
        variables.put("compile", compile());
        String url = Templates.expand(definition.artifact().template(), variables);
        String fileName = definition.artifact().fileName() != null
                ? Templates.expand(definition.artifact().fileName(), variables)
                : "BuildTools.jar";
        return new CoreArtifact(version, null, url, null, fileName,
                definition.javaRequirement().resolve(version), InstallKind.BUILD_TOOLS);
    }

    /** Какой артефакт собирать: spigot или craftbukkit (передаётся в BuildTools --compile). */
    public String compile() {
        String value = definition.source().get("compile");
        return value == null || value.isBlank() ? definition.id() : value;
    }
}

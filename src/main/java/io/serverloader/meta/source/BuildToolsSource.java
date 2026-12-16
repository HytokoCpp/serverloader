package io.serverloader.meta.source;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.mojang.MojangManifest;
import io.serverloader.net.Http;
import java.util.List;

/**
 * Spigot и CraftBukkit: готового jar нигде нет, ядро собирается BuildTools-ом локально.
 * Провайдер пока только честно отказывает — это следующий milestone.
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
        throw new ServerLoaderException(definition.name() + " собирается BuildTools, а не скачивается:"
                + "\n  это ядро требует локальной сборки (скачать BuildTools, запустить с --rev " + version + "),"
                + "\n  в текущей версии утилита так не умеет. Готовые ядра: vanilla, paper, folia, purpur,"
                + " leaf, gale, pufferfish, velocity, waterfall, travertine, fabric.");
    }
}

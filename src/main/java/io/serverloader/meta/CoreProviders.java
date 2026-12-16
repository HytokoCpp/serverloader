package io.serverloader.meta;

import io.serverloader.meta.source.ArtifactUrlSource;
import io.serverloader.meta.source.BuildToolsSource;
import io.serverloader.meta.source.FabricSource;
import io.serverloader.meta.source.ForgeInstallerSource;
import io.serverloader.meta.source.ModrinthSource;
import io.serverloader.meta.source.MohistSource;
import io.serverloader.meta.source.NoneSource;
import io.serverloader.meta.source.SpongeMavenSource;
import io.serverloader.meta.source.GithubReleasesSource;
import io.serverloader.meta.source.JenkinsSource;
import io.serverloader.meta.source.MojangSource;
import io.serverloader.meta.source.PaperMcV3Source;
import io.serverloader.meta.source.PurpurSource;
import io.serverloader.meta.source.StaticUrlSource;
import io.serverloader.net.Http;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Собирает провайдеров по каталогу: тип источника берётся из записи, поэтому новое ядро
 * того же типа не требует кода. Единственное место, где известно соответствие
 * «sourceType → класс».
 */
public final class CoreProviders {

    private final CoreCatalog catalog;
    private final Map<String, CoreProvider> providers = new LinkedHashMap<>();

    public CoreProviders(Http http) {
        this(http, CoreCatalog.loadDefault());
    }

    public CoreProviders(Http http, CoreCatalog catalog) {
        this.catalog = catalog;
        for (CoreDefinition definition : catalog.all()) {
            providers.put(definition.id(), create(definition, http));
        }
    }

    public static CoreProvider create(CoreDefinition definition, Http http) {
        return switch (definition.sourceType()) {
            case MOJANG -> new MojangSource(definition, http);
            case PAPERMC_V3 -> new PaperMcV3Source(definition, http);
            case PURPUR -> new PurpurSource(definition, http);
            case FABRIC -> new FabricSource(definition, http);
            case GITHUB_RELEASES -> new GithubReleasesSource(definition, http);
            case JENKINS -> new JenkinsSource(definition, http);
            case STATIC_URL -> new StaticUrlSource(definition, http);
            case ARTIFACT_URL -> new ArtifactUrlSource(definition, http);
            case SPONGE_MAVEN -> new SpongeMavenSource(definition, http);
            case MOHIST -> new MohistSource(definition, http);
            case MODRINTH -> new ModrinthSource(definition, http);
            case FORGE_INSTALLER -> definition.available()
                    ? new ForgeInstallerSource(definition, http)
                    : new NoneSource(definition);
            case BUILD_TOOLS -> new BuildToolsSource(definition, http);
            case NONE -> new NoneSource(definition);
        };
    }

    public CoreProvider get(String id) {
        String key = id == null ? "" : id.trim().toLowerCase(java.util.Locale.ROOT);
        CoreProvider provider = providers.get(key);
        if (provider == null) {
            throw new io.serverloader.cli.ServerLoaderException("Ядро '" + id
                    + "' не поддерживается. Доступны: " + String.join(", ", providers.keySet()));
        }
        return provider;
    }

    public CoreCatalog catalog() {
        return catalog;
    }

    public CoreDefinition definition(String id) {
        return catalog.require(id);
    }

    public List<String> ids() {
        return List.copyOf(providers.keySet());
    }
}

package io.serverloader.meta.source;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.meta.InstallKind;
import io.serverloader.net.Http;
import io.serverloader.util.Checksum;
import java.util.List;

/**
 * Ядро, у которого известен только адрес последнего файла (например BungeeCord: Jenkins закрыл
 * анонимный API, но артефакт lastSuccessfulBuild отдаётся). Версия одна — latest.
 */
public final class ArtifactUrlSource implements CoreProvider {

    private final CoreDefinition definition;
    private final Http http;

    public ArtifactUrlSource(CoreDefinition definition, Http http) {
        this.definition = definition;
        this.http = http;
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        return List.of("latest");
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
        if (!"latest".equalsIgnoreCase(version)) {
            throw new ServerLoaderException("У " + definition.name() + " доступна только версия latest:"
                    + " источник отдаёт лишь последний собранный файл");
        }
        String url = Templates.expand(definition.artifact().template(), definition.source());
        String fileName = definition.artifact().fileName() != null
                ? definition.artifact().fileName()
                : url.substring(url.lastIndexOf('/') + 1);
        return new CoreArtifact("latest", null, url, sidecarChecksum(url), fileName,
                definition.javaRequirement().resolve("latest"), InstallKind.JAR);
    }

    private Checksum sidecarChecksum(String url) {
        if (!definition.checksum().enabled() || definition.checksum().suffix() == null) {
            return null;
        }
        String value = http.getString(url + definition.checksum().suffix()).trim().split("\\s+")[0];
        return value.length() < 32 ? null
                : new Checksum(Checksum.Algorithm.fromId(definition.checksum().algo()), value);
    }
}

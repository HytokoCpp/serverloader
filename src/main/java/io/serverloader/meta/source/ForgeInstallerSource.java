package io.serverloader.meta.source;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.net.Http;
import java.util.List;

/**
 * Forge и NeoForge ставятся только инсталлятором: он качает библиотеки и раскладывает
 * серверный запуск. Готового server.jar у них нет, поэтому пока ядро честно сообщает,
 * что требует установки, вместо того чтобы качать не то.
 */
public final class ForgeInstallerSource implements CoreProvider {

    private final CoreDefinition definition;

    public ForgeInstallerSource(CoreDefinition definition, Http http) {
        this.definition = definition;
    }

    @Override
    public CoreDefinition definition() {
        return definition;
    }

    @Override
    public List<String> listVersions() {
        return List.of();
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
        throw new ServerLoaderException(definition.name() + " ставится официальным инсталлятором:"
                + "\n  он скачивает библиотеки и создаёт серверный запуск, готового jar нет."
                + "\n  Этот путь пока не реализован. Готовые ядра: serverloader cores list");
    }
}

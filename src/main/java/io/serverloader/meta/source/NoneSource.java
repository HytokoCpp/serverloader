package io.serverloader.meta.source;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.CoreProvider;
import io.serverloader.util.Checksum;
import java.util.List;

/**
 * Заглушка для мёртвых ядер: они есть в каталоге, чтобы `cores list` был полным,
 * но скачать их нельзя, и пользователь получает понятное объяснение вместо 404.
 */
public final class NoneSource implements CoreProvider {

    private final CoreDefinition definition;

    public NoneSource(CoreDefinition definition) {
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
    public String latestVersion() {
        throw unavailable();
    }

    @Override
    public CoreArtifact resolve(String version, String build) {
        throw unavailable();
    }

    private ServerLoaderException unavailable() {
        String reason = definition.notes() == null || definition.notes().isBlank()
                ? "источник закрыт или больше не раздаёт серверный jar"
                : definition.notes();
        return new ServerLoaderException(definition.name() + " недоступен: " + reason
                + "\nСписок рабочих ядер: serverloader cores list");
    }
}

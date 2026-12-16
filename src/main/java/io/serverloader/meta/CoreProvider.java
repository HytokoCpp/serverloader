package io.serverloader.meta;

import java.util.List;

/** Источник ядра: умеет перечислить версии и собрать артефакт для скачивания. */
public interface CoreProvider {

    CoreDefinition definition();

    default String id() {
        return definition().id();
    }

    /** Версии от новых к старым, только стабильные релизы. */
    List<String> listVersions();

    /** Билды конкретной версии от новых к старым, если источник их различает. */
    List<String> listBuilds(String version);

    /**
     * @param version версия игры или прокси
     * @param build   номер билда, тег или версия загрузчика; null — взять самый свежий
     */
    CoreArtifact resolve(String version, String build);

    /**
     * Канал сборки (STABLE/ALPHA/BETA) важен только для источников вроде PaperMC:
     * по умолчанию берётся STABLE, альфа — только по явному запросу пользователя.
     */
    default CoreArtifact resolve(String version, String build, String channel) {
        return resolve(version, build);
    }

    default String latestVersion() {
        return listVersions().stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Источник " + id() + " не отдал ни одной версии"));
    }

    default boolean supportsBuilds() {
        return true;
    }
}

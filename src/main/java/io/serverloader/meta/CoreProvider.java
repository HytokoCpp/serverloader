package io.serverloader.meta;

import java.util.List;

/** Источник ядра: умеет перечислить версии и собрать артефакт для скачивания. */
public interface CoreProvider {

    CoreId id();

    /** Версии от новых к старым, только стабильные релизы. */
    List<String> listVersions();

    /** Билды конкретной версии от новых к старым, если источник их вообще различает. */
    List<String> listBuilds(String version);

    /**
     * @param version версия Minecraft или прокси
     * @param build   номер билда или версия загрузчика; null — взять самый свежий
     */
    CoreArtifact resolve(String version, String build);

    default String latestVersion() {
        return listVersions().stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Источник " + id().id() + " не отдал ни одной версии"));
    }

    /** Подсказка для CLI: у ванилы билдов нет. */
    default boolean supportsBuilds() {
        return true;
    }
}

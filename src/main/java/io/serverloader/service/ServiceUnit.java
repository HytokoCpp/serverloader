package io.serverloader.service;

import java.nio.file.Path;

/**
 * Сгенерированный сервис: файл юнита/агента и его содержимое. Для Windows основной файл — это
 * .cmd-лаунчер, а задача schtasks ссылается на него; {@code taskName} хранит имя задачи.
 */
public record ServiceUnit(Path path, String content, String label, Path auxPath,
                          String auxContent, String taskName) {

    public static ServiceUnit file(Path path, String content, String label) {
        return new ServiceUnit(path, content, label, null, null, null);
    }

    public boolean hasAux() {
        return auxPath != null && auxContent != null;
    }
}

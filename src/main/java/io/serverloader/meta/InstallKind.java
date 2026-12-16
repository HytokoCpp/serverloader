package io.serverloader.meta;

/** Как превращать скачанный артефакт в готовый server.jar. */
public enum InstallKind {
    /** Файл уже является серверным jar — просто копируем в папку сервера. */
    JAR,
    /** Fabric: скачанный файл — инсталлятор, его надо прогнать, чтобы получить fabric-server-launch.jar. */
    FABRIC_INSTALLER
}

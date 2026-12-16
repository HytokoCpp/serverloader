package io.serverloader.meta;

/** Как превращать скачанный артефакт в готовый способ запуска сервера. */
public enum InstallKind {
    /** Файл уже является серверным jar — просто копируем в папку сервера. */
    JAR,
    /** Fabric: официальный fabric-installer собирает fabric-server-launch.jar. */
    FABRIC_INSTALLER,
    /** Quilt: официальный quilt-installer собирает quilt-server-launch.jar. */
    QUILT_INSTALLER,
    /** Fabric-подобный meta без рабочего инсталлятора: профиль server/json раскладываем сами. */
    PROFILE_INSTALLER,
    /** Forge/NeoForge: инсталлятор с --installServer раскладывает libraries и запуск. */
    FORGE_INSTALLER,
    /** Spigot/CraftBukkit: локальная сборка BuildTools по ревизии. */
    BUILD_TOOLS
}

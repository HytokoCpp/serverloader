package io.serverloader.meta;

import io.serverloader.util.Checksum;

/**
 * Готовое к скачиванию ядро: что качать, чем проверять, какая Java нужна и какой это билд.
 *
 * @param version   версия Minecraft (или версия прокси у Velocity)
 * @param build     номер билда Paper/Purpur, версия загрузчика Fabric, для vanilla — null
 * @param fileName  имя файла из источника, используется для кэша
 * @param javaMajor минимальная мажорная версия Java для запуска
 * @param kind      способ установки: просто jar или прогон инсталлятора Fabric
 */
public record CoreArtifact(
        String version,
        String build,
        String url,
        Checksum checksum,
        String fileName,
        int javaMajor,
        InstallKind kind) {

    public String buildOrDash() {
        return build == null || build.isBlank() ? "-" : build;
    }
}

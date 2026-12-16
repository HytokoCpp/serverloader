package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.meta.CoreArtifact;
import io.serverloader.meta.CoreDefinition;
import io.serverloader.meta.fabric.FabricProfile;
import io.serverloader.meta.mojang.MojangManifest;
import io.serverloader.meta.mojang.MojangVersionDetail;
import io.serverloader.net.Downloader;
import io.serverloader.net.Http;
import io.serverloader.util.AtomicFiles;
import io.serverloader.util.Checksum;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/**
 * Установка Fabric-подобного ядра по его серверному профилю из meta, без внешнего инсталлятора.
 * Так ставится LegacyFabric: её инсталлятор падает на версиях ≤1.12.2, потому что в профиле есть
 * клиентская lwjgl-platform, которой нет в maven базовым jar-ом (только natives-классификаторы).
 * Мы берём библиотеки профиля (клиентские natives серверу не нужны), ванильный server.jar от Mojang
 * и пишем маленький launch jar с Main-Class и Class-Path — ровно то же, что делает fabric-installer.
 */
final class ProfileInstaller {

    private final Http http;
    private final Downloader downloader;

    ProfileInstaller(Http http, Downloader downloader) {
        this.http = http;
        this.downloader = downloader;
    }

    void install(ServerLayout layout, CoreDefinition definition, CoreArtifact artifact, Path cacheDir) {
        String meta = definition.source().get("meta");
        String profileUrl = artifact.url();
        if (profileUrl == null || profileUrl.contains("{")) {
            profileUrl = meta + "/versions/loader/" + artifact.version() + "/" + artifact.build() + "/server/json";
        }
        System.out.println("Профиль " + definition.name() + " " + artifact.version()
                + " (загрузчик " + artifact.build() + ")");
        FabricProfile profile = FabricProfile.parse(http.getString(profileUrl));

        List<String> classpath = new ArrayList<>();
        List<FabricProfile.Library> libraries = profile.libraries().stream()
                .filter(library -> !library.natives())
                .toList();
        int index = 0;
        for (FabricProfile.Library library : libraries) {
            index++;
            String relative = library.mavenPath();
            Path target = layout.dir().resolve("libraries").resolve(relative);
            if (!usable(target)) {
                System.out.print("\r  библиотеки " + index + "/" + libraries.size() + "   ");
                System.out.flush();
                download(library.downloadUrl(), target);
            }
            classpath.add("libraries/" + relative);
        }
        if (!libraries.isEmpty()) {
            System.out.println();
        }

        String gameVersion = profile.inheritsFrom() != null && !profile.inheritsFrom().isBlank()
                ? profile.inheritsFrom() : artifact.version();
        downloadVanillaServer(layout, definition, gameVersion, cacheDir);

        Path launchJar = layout.jarFile(artifact.fileName());
        writeLaunchJar(launchJar, profile.launchMainClass(), profile.mainClass(), classpath);
        if (!io.serverloader.util.JarCheck.isValidJar(launchJar)) {
            throw new ServerLoaderException("Не удалось собрать " + artifact.fileName() + " в " + layout.dir());
        }
        System.out.println("Установлено: " + launchJar);
    }

    private void downloadVanillaServer(ServerLayout layout, CoreDefinition definition, String gameVersion,
                                       Path cacheDir) {
        String manifestUrl = definition.source().get("mojang");
        if (manifestUrl == null || manifestUrl.isBlank()) {
            throw new ServerLoaderException("В каталоге у " + definition.id() + " не указан source.mojang");
        }
        MojangManifest manifest = MojangManifest.parse(http.getString(manifestUrl));
        MojangManifest.Version entry = manifest.findRelease(gameVersion);
        MojangVersionDetail detail = MojangVersionDetail.parse(http.getString(entry.url()));
        System.out.println("Скачивание ванильного server.jar " + gameVersion);
        Path cached = downloader.fetch(detail.serverUrl(), Checksum.sha1(detail.serverSha1()),
                "minecraft_server-" + gameVersion + ".jar", cacheDir);
        downloader.install(cached, layout.jarFile(ServerInstaller.JAR_FILE));
    }

    private void download(String url, Path target) {
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try {
            http.download(url, part, -1, null);
            AtomicFiles.move(part, target);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось скачать библиотеку " + url + ": " + e.getMessage(), e);
        }
    }

    private static boolean usable(Path target) {
        try {
            return Files.isRegularFile(target) && Files.size(target) > 0;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * FabricServerLauncher берёт класс игры не из манифеста, а из соседнего
     * {@code fabric-server-launch.properties} (launch.mainClass=...), поэтому файл кладётся внутрь
     * launch jar — как это делает официальный fabric-installer.
     */
    private static void writeLaunchJar(Path target, String launcherClass, String gameMainClass,
                                       List<String> classpath) {
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.put(Attributes.Name.MAIN_CLASS, launcherClass);
        if (!classpath.isEmpty()) {
            attributes.put(Attributes.Name.CLASS_PATH, String.join(" ", classpath));
        }
        String fileName = target.getFileName().toString();
        String propertiesName = fileName.endsWith(".jar")
                ? fileName.substring(0, fileName.length() - 4) + ".properties"
                : fileName + ".properties";
        try {
            Files.createDirectories(target.toAbsolutePath().getParent());
            try (OutputStream out = Files.newOutputStream(target);
                 JarOutputStream jar = new JarOutputStream(out)) {
                jar.putNextEntry(new JarEntry("META-INF/MANIFEST.MF"));
                manifest.write(jar);
                jar.closeEntry();
                if (gameMainClass != null && !gameMainClass.isBlank()) {
                    jar.putNextEntry(new JarEntry(propertiesName));
                    jar.write(("launch.mainClass=" + gameMainClass + System.lineSeparator())
                            .getBytes(StandardCharsets.UTF_8));
                    jar.closeEntry();
                }
            }
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + target + ": " + e.getMessage(), e);
        }
    }
}

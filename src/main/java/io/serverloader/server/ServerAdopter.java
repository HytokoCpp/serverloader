package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.home.ServerLoaderHome;
import io.serverloader.meta.CoreCatalog;
import io.serverloader.meta.CoreDefinition;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * {@code adopt}: принимает уже готовую папку сервера, не трогая её файлы. Создаётся только
 * {@code server.json} (и запись в {@code adopted.json}, если папка вне {@code servers/}).
 * Ядро, версия и файл запуска берутся из {@link AdoptScanner}; явные флаги пользователя
 * перекрывают найденное, а не выясненное до конца показывается списком находок.
 */
public final class ServerAdopter {

    private ServerAdopter() {
    }

    public record Request(Path dir, String name, String core, String version, String java) {
    }

    public record Outcome(ServerManifest manifest, ServerLayout layout,
                           AdoptScanner.Detection detection, boolean indexed) {
    }

    public static Outcome adopt(ServerLoaderHome home, CoreCatalog catalog, Request request) {
        Path dir = request.dir().toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            throw new ServerLoaderException("Папка не найдена: " + dir);
        }
        ServerLayout layout = ServerLayout.of(dir);
        if (ServerManifest.exists(layout.manifestFile())) {
            throw new ServerLoaderException("В папке уже есть server.json: " + layout.manifestFile()
                    + "\nСервер уже подключён к утилите. Посмотреть: serverloader list");
        }
        String name = request.name() == null || request.name().isBlank()
                ? layout.name() : request.name().trim();
        if (!name.matches("[A-Za-z0-9._-]+")) {
            throw new ServerLoaderException("Имя сервера может содержать только буквы, цифры, точку,"
                    + " дефис и подчёркивание: " + name);
        }
        AdoptScanner.Detection detection = AdoptScanner.scan(dir, catalog);
        String coreId = null;
        if (request.core() != null && !request.core().isBlank()) {
            CoreDefinition definition = catalog.require(request.core());
            coreId = definition.id();
        } else {
            coreId = detection.coreId();
        }
        if (coreId == null) {
            throw undetermined(dir, detection, "ядро");
        }
        boolean sameCore = coreId.equals(detection.coreId());
        String version = request.version() == null || request.version().isBlank()
                ? (sameCore || detection.coreId() == null ? detection.version() : null)
                : request.version().trim();
        if (version == null || version.isBlank()) {
            throw undetermined(dir, detection, "версию");
        }
        String launch = detection.launchFile();
        if (launch == null) {
            launch = fallbackLaunch(dir);
        }
        if (launch == null) {
            throw new ServerLoaderException("Не нашёл файл запуска в " + dir
                    + "\nНужен server.jar или другой jar ядра в корне папки."
                    + "\nЧто нашлось:\n" + findings(detection));
        }
        String build = sameCore ? detection.build() : null;
        String java = request.java() == null || request.java().isBlank()
                ? Profile.AUTO_JAVA : request.java().trim();
        Integer port = ServerProperties.exists(layout) ? ServerProperties.port(layout) : null;
        Profile profile = Profile.ofMemory(Memory.DEFAULT).withJava(java);
        if (port != null) {
            profile = profile.withPort(port);
        }
        Path defaultDir = home.serverDir(name).toAbsolutePath().normalize();
        boolean indexed = !dir.equals(defaultDir);
        if (indexed) {
            Optional<Path> existing = AdoptedIndex.load(home).find(name);
            if (existing.isPresent() && !existing.get().equals(dir)) {
                throw new ServerLoaderException("Имя '" + name + "' уже занято сервером "
                        + existing.get() + "\nВыберите другое: --name <имя>");
            }
            if (Files.isDirectory(defaultDir)) {
                throw new ServerLoaderException("Имя '" + name + "' уже занято папкой " + defaultDir
                        + "\nВыберите другое: --name <имя>");
            }
        }
        ServerManifest manifest = ServerManifest.adopted(name, coreId, version.trim(), build, launch, profile);
        manifest.write(layout.manifestFile());
        if (indexed) {
            AdoptedIndex.register(home, name, dir);
        }
        return new Outcome(manifest, layout, detection, indexed);
    }

    private static String fallbackLaunch(Path dir) {
        Path serverJar = dir.resolve("server.jar");
        if (Files.isRegularFile(serverJar)) {
            return "server.jar";
        }
        List<Path> jars = new ArrayList<>();
        try (var entries = Files.list(dir)) {
            entries.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".jar"))
                    .forEach(jars::add);
        } catch (java.io.IOException e) {
            return null;
        }
        return jars.size() == 1 ? jars.get(0).getFileName().toString() : null;
    }

    private static ServerLoaderException undetermined(Path dir, AdoptScanner.Detection detection,
                                                     String what) {
        String message = "Не удалось определить " + what + " в " + dir
                + "\nЧто нашлось:\n" + findings(detection)
                + "Укажите явно: serverloader adopt " + dir
                + " --core <ядро> --version <версия>"
                + "\nЯдра: serverloader cores list";
        return new ServerLoaderException(message);
    }

    private static String findings(AdoptScanner.Detection detection) {
        if (detection.findings().isEmpty()) {
            return "  - ничего\n";
        }
        StringBuilder text = new StringBuilder();
        detection.findings().forEach(line -> text.append("  - ").append(line).append('\n'));
        return text.toString();
    }
}

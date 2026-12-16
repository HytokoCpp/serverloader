package io.serverloader.content;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.server.ServerManifest;
import io.serverloader.server.ServerRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/** Поиск установленного jar по slug, имени или файлу и чтение его метаданных. */
public final class PluginLocator {

    public record Located(Path jar, String folder, PluginMetadata metadata) {
    }

    private PluginLocator() {
    }

    public static String folder(ServerRegistry.Entry entry) {
        String core = entry.manifest() == null || entry.manifest().core() == null
                ? null : entry.manifest().core().id();
        return ContentTarget.forCore(core).map(ContentTarget::folder).orElse("plugins");
    }

    public static Located locate(ServerRegistry.Entry entry, String reference) {
        ServerManifest manifest = entry.manifest();
        Path direct = Path.of(reference);
        if (Files.isRegularFile(direct)) {
            return located(entry, direct);
        }
        String wanted = stripJar(reference);
        if (manifest != null) {
            for (ServerManifest.Content content : manifest.content()) {
                String file = stripJar(Path.of(content.file()).getFileName().toString());
                if (equals(content.slug(), wanted) || equals(content.name(), wanted)
                        || equals(file, wanted)) {
                    Path jar = entry.layout().dir().resolve(content.file());
                    if (!Files.isRegularFile(jar)) {
                        throw new ServerLoaderException("Файл " + jar + " из server.json не найден");
                    }
                    return located(entry, jar);
                }
            }
        }
        Path folder = entry.layout().dir().resolve(folder(entry));
        if (!Files.isDirectory(folder)) {
            throw new ServerLoaderException("Папка " + folder + " не найдена");
        }
        List<Path> jars = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            files.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".jar"))
                    .forEach(jars::add);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + folder + ": " + e.getMessage(), e);
        }
        List<Located> matches = new ArrayList<>();
        for (Path jar : jars) {
            String base = stripJar(jar.getFileName().toString());
            Optional<PluginMetadata> metadata = PluginMetadata.readQuietly(jar);
            boolean byFile = equals(base, wanted);
            boolean byName = metadata.map(value -> equals(value.name(), wanted)
                    || equals(value.id(), wanted)).orElse(false);
            if (byFile || byName) {
                matches.add(new Located(jar, folder(entry), metadata.orElseThrow(() ->
                        new ServerLoaderException("В " + jar + " нет поддерживаемых метаданных"))));
            }
        }
        if (matches.size() == 1) {
            return matches.get(0);
        }
        if (matches.size() > 1) {
            throw new ServerLoaderException("Плагин '" + reference + "' неоднозначен: "
                    + String.join(", ", matches.stream()
                    .map(match -> match.jar().getFileName().toString()).toList()));
        }
        throw new ServerLoaderException("Плагин '" + reference + "' не найден в " + folder
                + ". Что есть: " + (jars.isEmpty() ? "jar-файлов нет"
                : String.join(", ", jars.stream().map(jar -> jar.getFileName().toString()).toList())));
    }

    private static Located located(ServerRegistry.Entry entry, Path jar) {
        if (!Files.isRegularFile(jar)) {
            throw new ServerLoaderException("Файл плагина не найден: " + jar);
        }
        try {
            return new Located(jar, folder(entry), PluginMetadata.read(jar));
        } catch (ServerLoaderException e) {
            throw e;
        }
    }

    public static List<PluginMetadata> installed(ServerRegistry.Entry entry) {
        Path folder = entry.layout().dir().resolve(folder(entry));
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        List<PluginMetadata> result = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            files.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(".jar"))
                    .forEach(file -> PluginMetadata.readQuietly(file).ifPresent(result::add));
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + folder + ": " + e.getMessage(), e);
        }
        return result;
    }

    private static boolean equals(String left, String right) {
        return left != null && right != null && left.equalsIgnoreCase(right);
    }

    private static String stripJar(String name) {
        int dot = name.toLowerCase(Locale.ROOT).lastIndexOf(".jar");
        return dot > 0 ? name.substring(0, dot) : name;
    }
}

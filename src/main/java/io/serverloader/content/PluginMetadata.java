package io.serverloader.content;

import io.serverloader.cli.ServerLoaderException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Метаданные плагина из plugin.yml и/или paper-plugin.yml внутри jar. Bukkit-поля
 * (depend/softdepend) и Paper-блок dependencies.server сводятся в два списка; формат файла
 * сохраняется, чтобы команда info могла его показать.
 */
public record PluginMetadata(String format, String name, String version, String main,
                             String apiVersion, List<String> depend, List<String> softdepend,
                             String bootstrapper, String loader) {

    public PluginMetadata {
        depend = depend == null ? List.of() : List.copyOf(depend);
        softdepend = softdepend == null ? List.of() : List.copyOf(softdepend);
    }

    public static Optional<PluginMetadata> readQuietly(Path jar) {
        try {
            return Optional.of(read(jar));
        } catch (ServerLoaderException e) {
            return Optional.empty();
        }
    }

    public static PluginMetadata read(Path jar) {
        Map<String, Object> plugin = null;
        Map<String, Object> paper = null;
        String rawApi;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            plugin = yaml(zip, "plugin.yml");
            paper = yaml(zip, "paper-plugin.yml");
            rawApi = rawScalar(zip, plugin != null ? "plugin.yml" : "paper-plugin.yml",
                    "api-version");
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + jar + ": " + e.getMessage(), e);
        }
        if (plugin == null && paper == null) {
            throw new ServerLoaderException("В " + jar + " нет plugin.yml или paper-plugin.yml");
        }
        List<String> depend = new ArrayList<>(strings(plugin == null ? null : plugin.get("depend")));
        List<String> softdepend = new ArrayList<>(
                strings(plugin == null ? null : plugin.get("softdepend")));
        if (paper != null) {
            paperDependencies(paper, depend, softdepend);
        }
        String format = plugin != null && paper != null ? "plugin.yml + paper-plugin.yml"
                : plugin != null ? "plugin.yml" : "paper-plugin.yml";
        Map<String, Object> primary = plugin != null ? plugin : paper;
        Map<String, Object> secondary = plugin == null ? paper : plugin;
        return new PluginMetadata(
                format,
                string(primary.get("name"), secondary.get("name"), jar.getFileName().toString()),
                string(primary.get("version"), secondary.get("version"), "—"),
                string(primary.get("main"), secondary.get("main"), null),
                rawApi != null ? rawApi
                        : string(primary.get("api-version"), secondary.get("api-version"), null),
                dedupe(depend), dedupe(softdepend),
                string(paper == null ? null : paper.get("bootstrapper"), null, null),
                string(paper == null ? null : paper.get("loader"), null, null));
    }

    private static Map<String, Object> yaml(ZipFile zip, String name) {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) {
            return null;
        }
        try (InputStream in = zip.getInputStream(entry)) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
            if (!(loaded instanceof Map<?, ?> map)) {
                throw new ServerLoaderException(name + " не содержит YAML-объект");
            }
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            map.forEach((key, value) -> result.put(String.valueOf(key), value));
            return result;
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + name + ": " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new ServerLoaderException("Не удалось разобрать " + name + ": " + e.getMessage(), e);
        }
    }

    /** api-version: 1.20 SnakeYAML превращает в Double 1.2; исходный текст точнее. */
    private static String rawScalar(ZipFile zip, String entryName, String key) throws IOException {
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null) {
            return null;
        }
        try (InputStream in = zip.getInputStream(entry)) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            for (String line : text.split("\\R")) {
                java.util.regex.Matcher matcher = java.util.regex.Pattern
                        .compile("^\\s*" + java.util.regex.Pattern.quote(key)
                                + "\\s*:\\s*([^#]+?)\\s*$")
                        .matcher(line);
                if (matcher.find()) {
                    String value = matcher.group(1).trim();
                    if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"")
                            || value.startsWith("'") && value.endsWith("'"))) {
                        value = value.substring(1, value.length() - 1);
                    }
                    return value.isBlank() ? null : value;
                }
            }
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static void paperDependencies(Map<String, Object> paper, List<String> depend,
                                          List<String> softdepend) {
        Object dependencies = paper.get("dependencies");
        if (!(dependencies instanceof Map<?, ?> map)) {
            return;
        }
        Object server = map.get("server");
        if (!(server instanceof Map<?, ?> plugins)) {
            return;
        }
        plugins.forEach((key, value) -> {
            boolean required = true;
            if (value instanceof Map<?, ?> options) {
                Object flag = options.get("required");
                if (flag instanceof Boolean bool) {
                    required = bool;
                } else if (flag != null) {
                    required = !"false".equalsIgnoreCase(String.valueOf(flag));
                }
            }
            (required ? depend : softdepend).add(String.valueOf(key));
        });
    }

    private static List<String> strings(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof Collection<?> values) {
            List<String> result = new ArrayList<>();
            values.forEach(item -> result.add(String.valueOf(item).trim()));
            return result;
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String part : text.split(",")) {
            if (!part.isBlank()) {
                result.add(part.trim());
            }
        }
        return result;
    }

    private static List<String> dedupe(List<String> values) {
        Set<String> unique = new LinkedHashSet<>();
        values.stream().filter(value -> value != null && !value.isBlank()).forEach(unique::add);
        return List.copyOf(unique);
    }

    private static String string(Object first, Object second, String fallback) {
        if (first != null && !String.valueOf(first).isBlank()) {
            return String.valueOf(first);
        }
        if (second != null && !String.valueOf(second).isBlank()) {
            return String.valueOf(second);
        }
        return fallback;
    }
}

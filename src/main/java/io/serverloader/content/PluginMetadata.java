package io.serverloader.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;
import io.serverloader.cli.ServerLoaderException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlParseError;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlTable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Метаданные установленного jar: плагины читаются из plugin.yml/paper-plugin.yml, моды — из
 * fabric.mod.json, quilt.mod.json, META-INF/mods.toml и META-INF/neoforge.mods.toml. Зависимости
 * сводятся в depend/softdepend, формат сохраняется для команды info.
 */
public record PluginMetadata(String format, String kind, String id, String name, String version,
                             String main, String apiVersion, List<String> depend,
                             List<String> softdepend, String bootstrapper, String loader) {

    public static final String KIND_PLUGIN = "plugin";
    public static final String KIND_MOD = "mod";

    private static final Set<String> PLATFORM_DEPENDENCIES = Set.of(
            "minecraft", "java", "fabricloader", "quilt_loader", "forge", "neoforge",
            "javafml", "lowcodefml", "fabric", "quilt", "bukkit", "paper", "spigot",
            "velocity", "bungeecord", "waterfall");

    public PluginMetadata {
        depend = depend == null ? List.of() : List.copyOf(depend);
        softdepend = softdepend == null ? List.of() : List.copyOf(softdepend);
    }

    public boolean isMod() {
        return KIND_MOD.equals(kind);
    }

    public static boolean platformDependency(String name) {
        return name != null && PLATFORM_DEPENDENCIES.contains(name.toLowerCase(Locale.ROOT));
    }

    public static Optional<PluginMetadata> readQuietly(Path jar) {
        try {
            return Optional.of(read(jar));
        } catch (ServerLoaderException e) {
            return Optional.empty();
        }
    }

    public static PluginMetadata read(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            Map<String, Object> plugin = yaml(zip, "plugin.yml");
            Map<String, Object> paper = yaml(zip, "paper-plugin.yml");
            if (plugin != null || paper != null) {
                return pluginMetadata(zip, jar, plugin, paper);
            }
            JsonObject fabric = json(zip, "fabric.mod.json");
            if (fabric != null) {
                return fabricMetadata(fabric);
            }
            JsonObject quilt = json(zip, "quilt.mod.json");
            if (quilt != null) {
                return quiltMetadata(quilt);
            }
            TomlParseResult forge = toml(zip, "META-INF/mods.toml");
            if (forge != null) {
                return forgeMetadata("META-INF/mods.toml", forge);
            }
            TomlParseResult neo = toml(zip, "META-INF/neoforge.mods.toml");
            if (neo != null) {
                return forgeMetadata("META-INF/neoforge.mods.toml", neo);
            }
            throw new ServerLoaderException("В " + jar + " нет поддерживаемых метаданных:"
                    + " plugin.yml, paper-plugin.yml, fabric.mod.json, quilt.mod.json,"
                    + " META-INF/mods.toml или META-INF/neoforge.mods.toml");
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + jar + ": " + e.getMessage(), e);
        }
    }

    private static PluginMetadata pluginMetadata(ZipFile zip, Path jar, Map<String, Object> plugin,
                                                 Map<String, Object> paper) throws IOException {
        String rawApi = rawScalar(zip, plugin != null ? "plugin.yml" : "paper-plugin.yml",
                "api-version");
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
        String name = string(primary.get("name"), secondary.get("name"),
                jar.getFileName().toString());
        return new PluginMetadata(
                format,
                KIND_PLUGIN,
                name,
                name,
                string(primary.get("version"), secondary.get("version"), "—"),
                string(primary.get("main"), secondary.get("main"), null),
                rawApi != null ? rawApi
                        : string(primary.get("api-version"), secondary.get("api-version"), null),
                dedupe(depend), dedupe(softdepend),
                string(paper == null ? null : paper.get("bootstrapper"), null, null),
                string(paper == null ? null : paper.get("loader"), null, null));
    }

    private static PluginMetadata fabricMetadata(JsonObject root) {
        String id = string(root, "id");
        String name = string(root, "name");
        List<String> depend = new ArrayList<>();
        List<String> softdepend = new ArrayList<>();
        jsonDependencies(root.get("depends"), depend);
        jsonDependencies(root.get("recommends"), softdepend);
        jsonDependencies(root.get("suggests"), softdepend);
        return new PluginMetadata("fabric.mod.json", KIND_MOD, id, name == null ? id : name,
                string(root, "version"), null, null, dedupe(depend), dedupe(softdepend),
                null, "fabric");
    }

    private static PluginMetadata quiltMetadata(JsonObject root) {
        JsonObject loader = root.getAsJsonObject("quilt_loader");
        if (loader == null) {
            throw new ServerLoaderException("quilt.mod.json без quilt_loader");
        }
        String id = string(loader, "id");
        String name = id;
        JsonObject metadata = loader.getAsJsonObject("metadata");
        if (metadata != null && string(metadata, "name") != null) {
            name = string(metadata, "name");
        }
        List<String> depend = new ArrayList<>();
        List<String> softdepend = new ArrayList<>();
        JsonElement dependencies = loader.get("dependencies");
        if (dependencies != null && dependencies.isJsonArray()) {
            for (JsonElement element : dependencies.getAsJsonArray()) {
                if (element == null || element.isJsonNull()) {
                    continue;
                }
                if (element.isJsonPrimitive()) {
                    depend.add(element.getAsString());
                    continue;
                }
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject dependency = element.getAsJsonObject();
                String dependencyId = string(dependency, "id");
                if (dependencyId == null) {
                    continue;
                }
                boolean optional = dependency.has("optional")
                        && dependency.get("optional").isJsonPrimitive()
                        && dependency.get("optional").getAsBoolean();
                (optional ? softdepend : depend).add(dependencyId);
            }
        }
        return new PluginMetadata("quilt.mod.json", KIND_MOD, id, name,
                string(loader, "version"), null, null, dedupe(depend), dedupe(softdepend),
                null, "quilt");
    }

    private static PluginMetadata forgeMetadata(String fileName, TomlParseResult toml) {
        TomlArray mods = toml.getArray("mods");
        if (mods == null || mods.isEmpty()) {
            throw new ServerLoaderException("mods.toml без массива [[mods]]");
        }
        TomlTable mod = mods.getTable(0);
        if (mod == null) {
            throw new ServerLoaderException("mods.toml: [[mods]] не является таблицей");
        }
        String id = mod.getString("modId");
        String name = mod.getString("displayName");
        List<String> depend = new ArrayList<>();
        List<String> softdepend = new ArrayList<>();
        TomlTable dependencies = toml.getTable("dependencies");
        if (dependencies != null) {
            for (String key : dependencies.keySet()) {
                TomlArray entries = dependencies.getArray(key);
                if (entries == null) {
                    continue;
                }
                for (int i = 0; i < entries.size(); i++) {
                    TomlTable dependency = entries.getTable(i);
                    if (dependency == null) {
                        continue;
                    }
                    String dependencyId = dependency.getString("modId");
                    if (dependencyId == null) {
                        continue;
                    }
                    String type = dependency.getString("type");
                    boolean mandatory = !dependency.contains("mandatory")
                            || Boolean.TRUE.equals(dependency.getBoolean("mandatory"));
                    if (type != null) {
                        mandatory = !"optional".equalsIgnoreCase(type);
                    }
                    (mandatory ? depend : softdepend).add(dependencyId);
                }
            }
        }
        return new PluginMetadata(fileName, KIND_MOD, id, name == null ? id : name,
                mod.getString("version"), null, null, dedupe(depend), dedupe(softdepend),
                null, toml.getString("modLoader"));
    }

    private static void jsonDependencies(JsonElement element, List<String> target) {
        if (element == null || element.isJsonNull()) {
            return;
        }
        if (element.isJsonObject()) {
            element.getAsJsonObject().keySet().forEach(target::add);
            return;
        }
        if (element.isJsonArray()) {
            for (JsonElement item : element.getAsJsonArray()) {
                if (item != null && item.isJsonPrimitive()) {
                    target.add(item.getAsString());
                }
            }
        }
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
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, value) -> result.put(String.valueOf(key), value));
            return result;
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + name + ": " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new ServerLoaderException("Не удалось разобрать " + name + ": " + e.getMessage(), e);
        }
    }

    private static JsonObject json(ZipFile zip, String name) {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) {
            return null;
        }
        try (InputStream in = zip.getInputStream(entry)) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            JsonElement parsed = JsonParser.parseString(text);
            if (!parsed.isJsonObject()) {
                throw new ServerLoaderException(name + " не содержит JSON-объект");
            }
            return parsed.getAsJsonObject();
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + name + ": " + e.getMessage(), e);
        } catch (JsonSyntaxException e) {
            throw new ServerLoaderException("Не удалось разобрать " + name + ": " + e.getMessage(), e);
        }
    }

    private static TomlParseResult toml(ZipFile zip, String name) {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) {
            return null;
        }
        try (InputStream in = zip.getInputStream(entry)) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            TomlParseResult parsed = Toml.parse(text);
            if (parsed.hasErrors()) {
                TomlParseError error = parsed.errors().get(0);
                throw new ServerLoaderException("Не удалось разобрать " + name + ": "
                        + error.getMessage()
                        + (error.position() == null ? "" : " (строка " + error.position().line() + ")"));
            }
            return parsed;
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + name + ": " + e.getMessage(), e);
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

    private static String string(JsonObject object, String key) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        String value = primitive.getAsString();
        return value.isBlank() ? null : value;
    }
}

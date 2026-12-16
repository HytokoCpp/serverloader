package io.serverloader.content;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.server.ServerLayout;
import io.serverloader.server.ServerRegistry;
import io.serverloader.util.AtomicFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.MarkedYAMLException;

/**
 * Поиск конфигов установленного плагина или мода и точечная правка скалярного значения с
 * сохранением комментариев, порядка и форматирования. Поддержаны YAML, Java properties, JSON и
 * TOML; для каждого формата значение ищется по тексту, а результат проверяется его парсером.
 */
public final class PluginConfigs {

    public enum Format {
        YAML, PROPERTIES, JSON, TOML
    }

    private static final Set<String> EXTENSIONS = Set.of("yml", "yaml", "properties", "json", "toml");

    public record Match(Path file, int line, String value, boolean block) {
    }

    public record Edit(Path file, int line, String oldValue, String newValue, String diff,
                       String content) {
    }

    private PluginConfigs() {
    }

    public static List<Path> files(ServerRegistry.Entry entry, PluginLocator.Located located,
                                   String reference) {
        Path root = entry.layout().dir();
        Path content = root.resolve(located.folder());
        String jarBase = located.jar().getFileName().toString()
                .replaceFirst("(?i)\\.jar$", "");
        String referenceName = Path.of(reference).getFileName().toString();
        Set<Path> dirs = new LinkedHashSet<>();
        for (String name : List.of(value(located.metadata().id()), located.metadata().name(),
                referenceName, jarBase)) {
            dirs.add(content.resolve(name));
            dirs.add(root.resolve("config").resolve(name));
        }
        Set<Path> files = new LinkedHashSet<>();
        for (Path dir : dirs) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(dir, 3)) {
                walk.filter(Files::isRegularFile)
                        .filter(file -> supported(file.getFileName().toString()))
                        .sorted()
                        .forEach(file -> addFile(files, file));
            } catch (IOException e) {
                throw new ServerLoaderException("Не удалось прочитать " + dir + ": " + e.getMessage(), e);
            }
        }
        return List.copyOf(files);
    }

    public static List<Path> expectedDirs(ServerRegistry.Entry entry,
                                          PluginLocator.Located located,
                                          String reference) {
        Path root = entry.layout().dir();
        Path content = root.resolve(located.folder());
        String jarBase = located.jar().getFileName().toString()
                .replaceFirst("(?i)\\.jar$", "");
        String referenceName = Path.of(reference).getFileName().toString();
        List<Path> dirs = new ArrayList<>();
        for (String name : List.of(value(located.metadata().id()), located.metadata().name(),
                referenceName, jarBase)) {
            Path first = content.resolve(name);
            Path second = root.resolve("config").resolve(name);
            if (!dirs.contains(first)) {
                dirs.add(first);
            }
            if (!dirs.contains(second)) {
                dirs.add(second);
            }
        }
        return dirs;
    }

    public static Format format(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return switch (extension) {
            case "yml", "yaml" -> Format.YAML;
            case "properties" -> Format.PROPERTIES;
            case "json" -> Format.JSON;
            case "toml" -> Format.TOML;
            default -> throw new ServerLoaderException("Формат '" + extension + "' не поддерживается:"
                    + " только yml, yaml, properties, json и toml");
        };
    }

    public static String getAny(List<Path> files, String key) {
        return unique(files, key).value();
    }

    public static List<String> topLevelKeysAny(Path file) {
        return switch (format(file)) {
            case YAML -> topLevelKeys(file);
            case PROPERTIES -> PropertiesConfig.topLevelKeys(file);
            case JSON -> JsonConfig.topLevelKeys(file);
            case TOML -> TomlConfig.topLevelKeys(file);
        };
    }

    public static Edit editAny(List<Path> files, String key, String value) {
        Match match = unique(files, key);
        return switch (format(match.file())) {
            case YAML -> plan(match.file(), key, value).orElseThrow();
            case PROPERTIES -> PropertiesConfig.plan(match.file(), key, value);
            case JSON -> JsonConfig.plan(match.file(), key, value);
            case TOML -> TomlConfig.plan(match.file(), key, value);
        };
    }

    private static Match unique(List<Path> files, String key) {
        List<Match> matches = new ArrayList<>();
        for (Path file : files) {
            matches.addAll(matches(file, key));
        }
        if (matches.isEmpty()) {
            throw new ServerLoaderException("Ключ '" + key + "' не найден. Что есть: "
                    + (files.isEmpty() ? "конфигов нет"
                    : String.join(", ", files.stream().map(Path::toString).toList())));
        }
        if (matches.size() > 1) {
            throw new ServerLoaderException("Ключ '" + key + "' встречается несколько раз: "
                    + String.join(", ", matches.stream()
                    .map(match -> match.file() + ":" + match.line()).toList()));
        }
        return matches.get(0);
    }

    private static List<Match> matches(Path file, String key) {
        return switch (format(file)) {
            case YAML -> find(List.of(file), key).stream().toList();
            case PROPERTIES -> PropertiesConfig.matches(file, key);
            case JSON -> JsonConfig.matches(file, key);
            case TOML -> TomlConfig.matches(file, key);
        };
    }

    static Optional<Edit> plan(Path file, String key, String value) {
        String content = read(file);
        validate(content, file);
        List<Match> matches = find(content, file, key);
        if (matches.isEmpty()) {
            return Optional.empty();
        }
        if (matches.size() > 1) {
            throw new ServerLoaderException("Ключ '" + key + "' встречается несколько раз: "
                    + String.join(", ", matches.stream()
                    .map(match -> match.file() + ":" + match.line()).toList()));
        }
        return Optional.of(plan(file, content, matches.get(0), key, value));
    }

    public static List<Match> find(List<Path> files, String key) {
        if (key == null || key.isBlank()) {
            throw new ServerLoaderException("Ключ не может быть пустым");
        }
        List<Match> matches = new ArrayList<>();
        for (Path file : files) {
            String content = read(file);
            validate(content, file);
            matches.addAll(find(content, file, key));
        }
        if (matches.isEmpty()) {
            throw new ServerLoaderException("Ключ '" + key + "' не найден. Что есть: "
                    + (files.isEmpty() ? "YAML-конфигов нет"
                    : String.join(", ", files.stream().map(Path::toString).toList())));
        }
        if (matches.size() > 1) {
            throw new ServerLoaderException("Ключ '" + key + "' встречается несколько раз: "
                    + String.join(", ", matches.stream()
                    .map(match -> match.file() + ":" + match.line()).toList()));
        }
        return matches;
    }

    public static String get(List<Path> files, String key) {
        Match match = find(files, key).get(0);
        return match.value();
    }

    public static Edit edit(List<Path> files, String key, String value) {
        return plan(files, key, value);
    }

    static Edit plan(List<Path> files, String key, String value) {
        Match match = find(files, key).get(0);
        return plan(match.file(), read(match.file()), match, key, value);
    }

    private static Edit plan(Path file, String content, Match match, String key, String value) {
        if (match.block()) {
            throw new ServerLoaderException("Ключ '" + key + "' — блок или список; точечная"
                    + " правка скалярного значения не поддерживается");
        }
        String matchFile = match.file().toString();
        String newline = content.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<>(Arrays.asList(
                content.split("\\r\\n|\\n|\\r", -1)));
        int index = match.line() - 1;
        String oldLine = lines.get(index);
        String[] parts = splitValue(oldLine, key);
        String prefix = parts[0];
        String oldValue = parts[1];
        String trailing = parts[2];
        char quote = oldValue.startsWith("'") ? '\'' : oldValue.startsWith("\"") ? '"' : 0;
        String unquoted = unquote(oldValue);
        String formatted = format(value, quote);
        String newLine = prefix + formatted + trailing;
        lines.set(index, newLine);
        String updated = String.join(newline, lines);
        validate(updated, match.file());
        String diff = "--- " + matchFile + "\n+++ " + matchFile + "\n@@ -"
                + match.line() + " +" + match.line() + " @@\n-"
                + oldLine + "\n+" + newLine + "\n";
        return new Edit(match.file(), match.line(), unquoted, value, diff, updated);
    }

    public static void write(Edit edit) {
        try {
            AtomicFiles.writeString(edit.file(), edit.content());
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + edit.file() + ": "
                    + e.getMessage(), e);
        }
    }

    public static Path backup(ServerLayout layout, Path file) {
        Path relative = layout.dir().relativize(file);
        String stamp = java.time.format.DateTimeFormatter
                .ofPattern("yyyyMMdd-HHmmss-SSS").withZone(java.time.ZoneOffset.UTC)
                .format(java.time.Instant.now());
        Path target = layout.dir().resolve(".serverloader-config-backup")
                .resolve(stamp).resolve(relative);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(file, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось сохранить копию " + file + ": "
                    + e.getMessage(), e);
        }
        return target;
    }

    public static List<String> topLevelKeys(Path file) {
        String content = read(file);
        validate(content, file);
        Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(content);
        if (loaded == null) {
            return List.of();
        }
        if (!(loaded instanceof Map<?, ?> map)) {
            throw new ServerLoaderException("Корень " + file + " — не YAML-объект");
        }
        List<String> keys = new ArrayList<>();
        map.keySet().forEach(key -> keys.add(String.valueOf(key)));
        return keys;
    }

    private static void addFile(Set<Path> files, Path file) {
        for (Path existing : files) {
            try {
                if (Files.isSameFile(existing, file)) {
                    return;
                }
            } catch (IOException ignored) {
                // разные пути: добавим как отдельный файл
            }
        }
        files.add(file);
    }

    private static String value(String text) {
        return text == null || text.isBlank() ? "—" : text;
    }

    private static boolean supported(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + file + ": " + e.getMessage(), e);
        }
    }

    private static void validate(String content, Path file) {
        try {
            new Yaml(new SafeConstructor(new LoaderOptions())).load(content);
        } catch (MarkedYAMLException e) {
            int line = e.getProblemMark() == null ? 0 : e.getProblemMark().getLine() + 1;
            throw new ServerLoaderException("Битый YAML в " + file + ", строка " + line + ": "
                    + e.getProblem());
        } catch (RuntimeException e) {
            throw new ServerLoaderException("Битый YAML в " + file + ": " + e.getMessage());
        }
    }

    private static List<Match> find(String content, Path file, String key) {
        List<String> lines = Arrays.asList(content.split("\\r\\n|\\n|\\r", -1));
        List<Match> matches = new ArrayList<>();
        List<Stack> stack = new ArrayList<>();
        String[] wanted = key.split("\\.", -1);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("---")
                    || trimmed.startsWith("...") || trimmed.startsWith("-")) {
                continue;
            }
            int indent = indent(line);
            int colon = colon(line);
            if (colon <= 0) {
                continue;
            }
            String name = unquote(line.substring(indent, colon).trim());
            while (!stack.isEmpty() && stack.getLast().indent() >= indent) {
                stack.removeLast();
            }
            List<String> path = new ArrayList<>();
            stack.forEach(item -> path.add(item.key()));
            path.add(name);
            if (path.size() == wanted.length && path.equals(Arrays.asList(wanted))) {
                String value = value(line, colon);
                boolean block = value.isBlank() && hasChildren(lines, i, indent);
                matches.add(new Match(file, i + 1, unquote(value), block));
            }
            stack.add(new Stack(indent, name));
        }
        return matches;
    }

    private static int indent(String line) {
        int spaces = 0;
        while (spaces < line.length() && line.charAt(spaces) == ' ') {
            spaces++;
        }
        if (spaces < line.length() && line.charAt(spaces) == '\t') {
            throw new ServerLoaderException("YAML с табуляцией не поддерживается: " + line.trim());
        }
        return spaces;
    }

    private static boolean hasChildren(List<String> lines, int index, int indent) {
        for (int i = index + 1; i < lines.size(); i++) {
            String next = lines.get(i);
            if (next.isBlank() || next.trim().startsWith("#")) {
                continue;
            }
            return indent(next) > indent;
        }
        return false;
    }

    private static int colon(String line) {
        boolean single = false;
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\'' && !quoted) {
                single = !single;
            } else if (c == '"' && !single && (i == 0 || line.charAt(i - 1) != '\\')) {
                quoted = !quoted;
            } else if (c == ':' && !single && !quoted) {
                return i;
            }
        }
        return -1;
    }

    private static String value(String line, int colon) {
        int start = colon + 1;
        while (start < line.length() && Character.isWhitespace(line.charAt(start))) {
            start++;
        }
        if (start >= line.length() || line.charAt(start) == '#') {
            return "";
        }
        if (line.charAt(start) == '\'' || line.charAt(start) == '"') {
            char quote = line.charAt(start);
            int end = start + 1;
            while (end < line.length()) {
                if (line.charAt(end) == quote) {
                    if (quote == '\'' && end + 1 < line.length() && line.charAt(end + 1) == '\'') {
                        end += 2;
                        continue;
                    }
                    if (quote == '"' && line.charAt(end - 1) == '\\') {
                        end++;
                        continue;
                    }
                    return line.substring(start, end + 1);
                }
                end++;
            }
            return line.substring(start);
        }
        int end = start;
        while (end < line.length()) {
            if (line.charAt(end) == '#'
                    && (end == start || Character.isWhitespace(line.charAt(end - 1)))) {
                break;
            }
            end++;
        }
        return line.substring(start, end).trim();
    }

    private static String[] splitValue(String line, String key) {
        int colon = colon(line);
        if (colon <= 0) {
            throw new ServerLoaderException("Не удалось разобрать строку " + line);
        }
        int start = colon + 1;
        while (start < line.length() && Character.isWhitespace(line.charAt(start))) {
            start++;
        }
        String raw = value(line, colon);
        if (raw.isEmpty()) {
            return new String[]{line.substring(0, start), "", line.substring(start)};
        }
        int rawStart = line.indexOf(raw, start);
        int rawEnd = rawStart + raw.length();
        return new String[]{line.substring(0, rawStart), raw,
                line.substring(rawEnd)};
    }

    private static String format(String value, char quote) {
        if (value == null) {
            value = "";
        }
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new ServerLoaderException("Значение не должно содержать перевод строки");
        }
        if (quote == '\'') {
            return "'" + value.replace("'", "''") + "'";
        }
        if (quote == '"') {
            return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        }
        if (plainSafe(value)) {
            return value;
        }
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static boolean plainSafe(String value) {
        if (value.isEmpty() || !value.equals(value.trim())) {
            return false;
        }
        String first = value.substring(0, 1);
        if ("-?:,[]{}#&*!|>'\"%@`".contains(first)) {
            return false;
        }
        return !value.contains(": ") && !value.contains(" #") && !value.contains("\t");
    }

    private static String unquote(String value) {
        if (value == null || value.length() < 2) {
            return value == null ? "" : value;
        }
        if (value.startsWith("'") && value.endsWith("'")) {
            return value.substring(1, value.length() - 1).replace("''", "'");
        }
        if (value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1)
                    .replace("\\\"", "\"").replace("\\\\", "\\");
        }
        return value;
    }

    private record Stack(int indent, String key) {
    }
}

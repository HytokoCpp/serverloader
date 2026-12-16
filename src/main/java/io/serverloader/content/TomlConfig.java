package io.serverloader.content;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.tomlj.Toml;
import org.tomlj.TomlParseError;
import org.tomlj.TomlParseResult;

/** Точечная правка скалярного значения TOML: секции, ключи и форматирование сохраняются. */
final class TomlConfig {

    private TomlConfig() {
    }

    static List<String> topLevelKeys(Path file) {
        String content = read(file);
        TomlParseResult parsed = validate(content, file);
        return new ArrayList<>(parsed.keySet());
    }

    static List<PluginConfigs.Match> matches(Path file, String key) {
        String content = read(file);
        validate(content, file);
        List<PluginConfigs.Match> matches = new ArrayList<>();
        List<String> lines = lines(content);
        List<String> table = new ArrayList<>();
        boolean arrayTable = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Header header = header(line);
            if (header != null) {
                table = header.path();
                arrayTable = header.arrayTable();
                continue;
            }
            Entry entry = entry(line, table, arrayTable);
            if (entry != null && entry.path().equals(key)) {
                matches.add(new PluginConfigs.Match(file, i + 1, entry.value(), entry.block()));
            }
        }
        return matches;
    }

    static PluginConfigs.Edit plan(Path file, String key, String value) {
        String content = read(file);
        validate(content, file);
        String newline = content.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<>(lines(content));
        List<String> table = new ArrayList<>();
        boolean arrayTable = false;
        int index = -1;
        Entry found = null;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Header header = header(line);
            if (header != null) {
                table = header.path();
                arrayTable = header.arrayTable();
                continue;
            }
            Entry entry = entry(line, table, arrayTable);
            if (entry == null || !entry.path().equals(key)) {
                continue;
            }
            if (index >= 0) {
                throw new ServerLoaderException("Ключ '" + key + "' встречается несколько раз: "
                        + file + ":" + (index + 1) + " и " + file + ":" + (i + 1));
            }
            index = i;
            found = entry;
        }
        if (found == null) {
            throw new ServerLoaderException("Ключ '" + key + "' не найден в " + file);
        }
        if (found.block()) {
            throw new ServerLoaderException("Ключ '" + key + "' — массив, таблица или"
                    + " многострочное значение; точечная правка не поддерживается");
        }
        if (found.arrayTable()) {
            throw new ServerLoaderException("Ключ '" + key + "' находится в секции [[...]];"
                    + " правка таких секций не поддерживается");
        }
        String line = lines.get(index);
        String oldLine = line;
        String updatedLine = line.substring(0, found.valueStart())
                + format(found, value) + line.substring(found.valueEnd());
        lines.set(index, updatedLine);
        String updated = String.join(newline, lines);
        validate(updated, file);
        String diff = "--- " + file + "\n+++ " + file + "\n@@ -" + (index + 1) + " +"
                + (index + 1) + " @@\n-" + oldLine + "\n+" + updatedLine + "\n";
        return new PluginConfigs.Edit(file, index + 1, found.value(), value, diff, updated);
    }

    static void write(PluginConfigs.Edit edit) {
        try {
            AtomicFiles.writeString(edit.file(), edit.content());
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + edit.file() + ": "
                    + e.getMessage(), e);
        }
    }

    private record Header(List<String> path, boolean arrayTable) {
    }

    private record Entry(String path, String value, int valueStart, int valueEnd, boolean block,
                         boolean arrayTable) {
    }

    private static Header header(String line) {
        String trimmed = line.trim();
        if (!trimmed.startsWith("[")) {
            return null;
        }
        boolean array = trimmed.startsWith("[[");
        int close = array ? trimmed.indexOf("]]") : trimmed.indexOf(']');
        if (close < 0) {
            return null;
        }
        String inside = trimmed.substring(array ? 2 : 1, close);
        return new Header(parts(inside), array);
    }

    private static Entry entry(String line, List<String> table, boolean arrayTable) {
        int equals = equals(line);
        if (equals < 0) {
            return null;
        }
        List<String> keyParts = parts(line.substring(0, equals));
        if (keyParts.isEmpty()) {
            return null;
        }
        List<String> path = new ArrayList<>(table);
        path.addAll(keyParts);
        int valueStart = equals + 1;
        while (valueStart < line.length() && Character.isWhitespace(line.charAt(valueStart))) {
            valueStart++;
        }
        int valueEnd = line.length();
        char quote = 0;
        for (int i = valueStart; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
                continue;
            }
            if (c == '#') {
                valueEnd = i;
                break;
            }
        }
        while (valueEnd > valueStart && Character.isWhitespace(line.charAt(valueEnd - 1))) {
            valueEnd--;
        }
        String raw = line.substring(valueStart, valueEnd);
        boolean block = raw.startsWith("[") || raw.startsWith("{")
                || raw.startsWith("\"\"\"") || raw.startsWith("'''");
        String value = block ? raw : unquote(raw);
        return new Entry(String.join(".", path), value, valueStart, valueEnd, block, arrayTable);
    }

    private static int equals(String line) {
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '#') {
                return -1;
            } else if (c == '=') {
                return i;
            }
        }
        return -1;
    }

    private static List<String> parts(String text) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else {
                    current.append(c);
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '.') {
                add(parts, current);
            } else {
                current.append(c);
            }
        }
        add(parts, current);
        return parts;
    }

    private static void add(List<String> parts, StringBuilder current) {
        String part = current.toString().trim();
        if (!part.isEmpty()) {
            parts.add(part);
        }
        current.setLength(0);
    }

    private static String format(Entry found, String value) {
        if (value == null) {
            value = "";
        }
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new ServerLoaderException("Значение не должно содержать перевод строки");
        }
        String raw = found.value().isBlank() ? "" : found.value();
        char oldQuote = raw.startsWith("'") ? '\'' : raw.startsWith("\"") ? '"' : 0;
        if (oldQuote == '\'') {
            if (value.indexOf('\'') < 0) {
                return "'" + value + "'";
            }
            return basic(value);
        }
        if (oldQuote == '"') {
            return basic(value);
        }
        if (raw.equals("true") || raw.equals("false")) {
            if (!value.equals("true") && !value.equals("false")) {
                throw new ServerLoaderException("Ключ '" + found.path()
                        + "' — boolean; значение должно быть true или false");
            }
            return value;
        }
        if (raw.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")) {
            if (!value.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")) {
                throw new ServerLoaderException("Ключ '" + found.path()
                        + "' — число; значение '" + value + "' не является числом");
            }
            return value;
        }
        return basic(value);
    }

    private static String basic(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("'") && value.endsWith("'")) {
            return value.substring(1, value.length() - 1);
        }
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return basicUnescape(value.substring(1, value.length() - 1));
        }
        return value;
    }

    private static String basicUnescape(String value) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '\\' || i + 1 >= value.length()) {
                out.append(c);
                continue;
            }
            char next = value.charAt(++i);
            switch (next) {
                case 't' -> out.append('\t');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case '"' -> out.append('"');
                case '\\' -> out.append('\\');
                default -> out.append(next);
            }
        }
        return out.toString();
    }

    private static List<String> lines(String content) {
        return Arrays.asList(content.split("\\r\\n|\\n|\\r", -1));
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + file + ": " + e.getMessage(), e);
        }
    }

    private static TomlParseResult validate(String content, Path file) {
        TomlParseResult parsed = Toml.parse(content);
        if (parsed.hasErrors()) {
            TomlParseError error = parsed.errors().get(0);
            throw new ServerLoaderException("Битый TOML в " + file
                    + (error.position() == null ? "" : ", строка " + error.position().line())
                    + ": " + error.getMessage());
        }
        return parsed;
    }
}

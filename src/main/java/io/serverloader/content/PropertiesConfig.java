package io.serverloader.content;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.AtomicFiles;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/** Точечная правка скалярного значения в .properties с сохранением комментариев и разделителя. */
final class PropertiesConfig {

    private PropertiesConfig() {
    }

    static List<String> topLevelKeys(Path file) {
        String content = read(file);
        validate(content, file);
        List<String> keys = new ArrayList<>();
        for (String line : lines(content)) {
            Entry entry = entry(line);
            if (entry != null) {
                keys.add(entry.key());
            }
        }
        return keys;
    }

    static List<PluginConfigs.Match> matches(Path file, String key) {
        String content = read(file);
        validate(content, file);
        List<PluginConfigs.Match> matches = new ArrayList<>();
        List<String> lines = lines(content);
        for (int i = 0; i < lines.size(); i++) {
            Entry entry = entry(lines.get(i));
            if (entry != null && entry.key().equals(key)) {
                matches.add(new PluginConfigs.Match(file, i + 1, unescape(entry.value()), entry.block()));
            }
        }
        return matches;
    }

    static PluginConfigs.Edit plan(Path file, String key, String value) {
        String content = read(file);
        validate(content, file);
        String newline = content.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<>(lines(content));
        int index = -1;
        Entry found = null;
        for (int i = 0; i < lines.size(); i++) {
            Entry entry = entry(lines.get(i));
            if (entry != null && entry.key().equals(key)) {
                if (index >= 0) {
                    throw new ServerLoaderException("Ключ '" + key + "' встречается несколько раз: "
                            + file + ":" + (index + 1) + " и " + file + ":" + (i + 1));
                }
                index = i;
                found = entry;
            }
        }
        if (found == null) {
            throw new ServerLoaderException("Ключ '" + key + "' не найден в " + file);
        }
        if (found.block()) {
            throw new ServerLoaderException("Ключ '" + key + "' перенесён на следующую строку;"
                    + " правка такого значения не поддерживается");
        }
        String line = lines.get(index);
        String oldLine = line;
        String updatedLine = line.substring(0, found.valueStart())
                + escape(value) + line.substring(found.valueEnd());
        lines.set(index, updatedLine);
        String updated = String.join(newline, lines);
        validate(updated, file);
        String diff = "--- " + file + "\n+++ " + file + "\n@@ -" + (index + 1) + " +"
                + (index + 1) + " @@\n-" + oldLine + "\n+" + updatedLine + "\n";
        return new PluginConfigs.Edit(file, index + 1, unescape(found.value()), value, diff,
                updated);
    }

    static void write(PluginConfigs.Edit edit) {
        try {
            AtomicFiles.writeString(edit.file(), edit.content());
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + edit.file() + ": "
                    + e.getMessage(), e);
        }
    }

    private record Entry(String key, String value, int valueStart, int valueEnd, boolean block) {
    }

    private static Entry entry(String line) {
        int start = 0;
        while (start < line.length() && Character.isWhitespace(line.charAt(start))) {
            start++;
        }
        if (start >= line.length() || line.charAt(start) == '#' || line.charAt(start) == '!') {
            return null;
        }
        int separator = -1;
        for (int i = start; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\') {
                i++;
                continue;
            }
            if (c == '=' || c == ':') {
                separator = i;
                break;
            }
        }
        if (separator < 0) {
            return null;
        }
        String key = line.substring(start, separator).trim();
        if (key.isEmpty()) {
            return null;
        }
        int valueStart = separator + 1;
        while (valueStart < line.length() && Character.isWhitespace(line.charAt(valueStart))) {
            valueStart++;
        }
        int valueEnd = line.length();
        while (valueEnd > valueStart && Character.isWhitespace(line.charAt(valueEnd - 1))) {
            valueEnd--;
        }
        String value = line.substring(valueStart, valueEnd);
        boolean block = endsWithContinuation(line);
        return new Entry(key, value, valueStart, valueEnd, block);
    }

    private static boolean endsWithContinuation(String line) {
        int backslashes = 0;
        for (int i = line.length() - 1; i >= 0 && line.charAt(i) == '\\'; i--) {
            backslashes++;
        }
        return backslashes % 2 == 1;
    }

    private static List<String> lines(String content) {
        return Arrays.asList(content.split("\\r\\n|\\n|\\r", -1));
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
            new Properties().load(new StringReader(content));
        } catch (IOException | IllegalArgumentException e) {
            throw new ServerLoaderException("Битый properties в " + file + ": " + e.getMessage());
        }
    }

    private static String escape(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new ServerLoaderException("Значение не должно содержать перевод строки");
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') {
                out.append("\\\\");
            } else if (c == ' ' && (i == 0 || i == value.length() - 1)) {
                out.append("\\ ");
            } else if (c == '\t' || c == '\f') {
                out.append(c == '\t' ? "\\t" : "\\f");
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String unescape(String value) {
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
                case 'f' -> out.append('\f');
                case 'u' -> {
                    if (i + 4 >= value.length()) {
                        out.append("\\u");
                    } else {
                        try {
                            out.append((char) Integer.parseInt(value.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (NumberFormatException e) {
                            out.append("\\u");
                        }
                    }
                }
                default -> out.append(next);
            }
        }
        return out.toString();
    }
}

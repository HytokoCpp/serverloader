package io.serverloader.content;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.AtomicFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Точечная правка скалярного значения JSON по текстовой позиции токена. */
final class JsonConfig {

    private enum Kind {
        STRING, NUMBER, BOOLEAN, NULL
    }

    private record Token(int start, int end, Kind kind, String decoded) {
    }

    private record Scan(String text, List<PathValue> values) {
    }

    private record PathValue(String path, int start, int end, Kind kind,
                             String decoded, int line) {
    }

    private JsonConfig() {
    }

    static List<String> topLevelKeys(Path file) {
        String content = read(file);
        validate(content, file);
        JsonElement root = JsonParser.parseString(content);
        if (!root.isJsonObject()) {
            throw new ServerLoaderException("Корень " + file + " — не JSON-объект");
        }
        return new ArrayList<>(root.getAsJsonObject().keySet());
    }

    static List<PluginConfigs.Match> matches(Path file, String key) {
        Scan scan = scan(file);
        List<PluginConfigs.Match> result = new ArrayList<>();
        for (PathValue value : scan.values()) {
            if (value.path().equals(key)) {
                result.add(new PluginConfigs.Match(file, value.line(), value.decoded(), false));
            }
        }
        return result;
    }

    static PluginConfigs.Edit plan(Path file, String key, String value) {
        Scan scan = scan(file);
        PathValue found = null;
        for (PathValue candidate : scan.values()) {
            if (!candidate.path().equals(key)) {
                continue;
            }
            if (found != null) {
                throw new ServerLoaderException("Ключ '" + key + "' встречается несколько раз: "
                        + file + ":" + found.line() + " и " + file + ":" + candidate.line());
            }
            found = candidate;
        }
        if (found == null) {
            throw new ServerLoaderException("Ключ '" + key + "' не найден в " + file);
        }
        String formatted = format(found, value);
        String text = scan.text();
        String updated = text.substring(0, found.start()) + formatted + text.substring(found.end());
        validate(updated, file);
        int lineStart = text.lastIndexOf('\n', found.start() - 1) + 1;
        int lineEnd = text.indexOf('\n', found.end());
        if (lineEnd < 0) {
            lineEnd = text.length();
        }
        String oldLine = text.substring(lineStart, lineEnd);
        String newLine = text.substring(lineStart, found.start()) + formatted
                + text.substring(found.end(), lineEnd);
        String diff = "--- " + file + "\n+++ " + file + "\n@@ -" + found.line() + " +"
                + found.line() + " @@\n-" + oldLine + "\n+" + newLine + "\n";
        return new PluginConfigs.Edit(file, found.line(), found.decoded(), value, diff, updated);
    }

    static void write(PluginConfigs.Edit edit) {
        try {
            AtomicFiles.writeString(edit.file(), edit.content());
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + edit.file() + ": "
                    + e.getMessage(), e);
        }
    }

    private static String format(PathValue found, String value) {
        if (value == null) {
            value = "";
        }
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new ServerLoaderException("Значение не должно содержать перевод строки");
        }
        String wanted = value;
        return switch (found.kind()) {
            case STRING -> quote(wanted);
            case BOOLEAN -> {
                if (!"true".equals(wanted) && !"false".equals(wanted)) {
                    throw new ServerLoaderException("Ключ '" + found.path()
                            + "' — boolean; значение должно быть true или false");
                }
                yield wanted;
            }
            case NUMBER -> {
                if (!wanted.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")) {
                    throw new ServerLoaderException("Ключ '" + found.path()
                            + "' — число; значение '" + wanted + "' не является числом");
                }
                yield wanted;
            }
            case NULL -> throw new ServerLoaderException("Ключ '" + found.path()
                    + "' — null; замена скалярного null не поддерживается");
        };
    }

    private static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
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

    private static Scan scan(Path file) {
        String text = read(file);
        validate(text, file);
        List<PathValue> values = new ArrayList<>();
        int[] pos = {0};
        try {
            skip(text, pos);
            value(text, pos, "", values, 0);
            skip(text, pos);
            if (pos[0] != text.length()) {
                throw new ServerLoaderException("Лишние данные после JSON в " + file);
            }
        } catch (ServerLoaderException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ServerLoaderException("Битый JSON в " + file + ": " + e.getMessage());
        }
        return new Scan(text, values);
    }

    private static void value(String text, int[] pos, String path, List<PathValue> values,
                              int depth) {
        if (depth > 128) {
            throw new ServerLoaderException("Слишком глубокая вложенность JSON");
        }
        skip(text, pos);
        if (pos[0] >= text.length()) {
            throw new ServerLoaderException("Неожиданный конец JSON");
        }
        char c = text.charAt(pos[0]);
        if (c == '{') {
            object(text, pos, path, values, depth);
        } else if (c == '[') {
            array(text, pos, values, depth);
        } else if (c == '"') {
            Token token = string(text, pos);
            if (path != null) {
                values.add(pathValue(text, token, path));
            }
        } else if (c == 't' || c == 'f') {
            Token token = literal(text, pos, c == 't' ? "true" : "false", Kind.BOOLEAN);
            if (path != null) {
                values.add(pathValue(text, token, path));
            }
        } else if (c == 'n') {
            Token token = literal(text, pos, "null", Kind.NULL);
            if (path != null) {
                values.add(pathValue(text, token, path));
            }
        } else if (c == '-' || Character.isDigit(c)) {
            Token token = number(text, pos);
            if (path != null) {
                values.add(pathValue(text, token, path));
            }
        } else {
            throw new ServerLoaderException("Неожиданный символ JSON: " + c);
        }
    }

    private static void object(String text, int[] pos, String path, List<PathValue> values,
                               int depth) {
        pos[0]++;
        skip(text, pos);
        if (pos[0] < text.length() && text.charAt(pos[0]) == '}') {
            pos[0]++;
            return;
        }
        while (true) {
            skip(text, pos);
            if (pos[0] >= text.length() || text.charAt(pos[0]) != '"') {
                throw new ServerLoaderException("Ожидался ключ JSON-объекта");
            }
            Token key = string(text, pos);
            skip(text, pos);
            expect(text, pos, ':');
            String child = path == null ? null : path.isEmpty()
                    ? key.decoded() : path + "." + key.decoded();
            value(text, pos, child, values, depth + 1);
            skip(text, pos);
            if (pos[0] < text.length() && text.charAt(pos[0]) == ',') {
                pos[0]++;
                continue;
            }
            expect(text, pos, '}');
            return;
        }
    }

    private static void array(String text, int[] pos, List<PathValue> values, int depth) {
        pos[0]++;
        skip(text, pos);
        if (pos[0] < text.length() && text.charAt(pos[0]) == ']') {
            pos[0]++;
            return;
        }
        while (true) {
            value(text, pos, null, values, depth + 1);
            skip(text, pos);
            if (pos[0] < text.length() && text.charAt(pos[0]) == ',') {
                pos[0]++;
                continue;
            }
            expect(text, pos, ']');
            return;
        }
    }

    private static Token string(String text, int[] pos) {
        int start = pos[0];
        pos[0]++;
        StringBuilder decoded = new StringBuilder();
        while (pos[0] < text.length()) {
            char c = text.charAt(pos[0]);
            if (c == '"') {
                pos[0]++;
                return new Token(start, pos[0], Kind.STRING, decoded.toString());
            }
            if (c == '\\') {
                pos[0]++;
                if (pos[0] >= text.length()) {
                    break;
                }
                char next = text.charAt(pos[0]++);
                switch (next) {
                    case '"' -> decoded.append('"');
                    case '\\' -> decoded.append('\\');
                    case '/' -> decoded.append('/');
                    case 'b' -> decoded.append('\b');
                    case 'f' -> decoded.append('\f');
                    case 'n' -> decoded.append('\n');
                    case 'r' -> decoded.append('\r');
                    case 't' -> decoded.append('\t');
                    case 'u' -> {
                        if (pos[0] + 4 > text.length()) {
                            throw new ServerLoaderException("Незавершённый \\u в JSON");
                        }
                        String hex = text.substring(pos[0], pos[0] + 4);
                        try {
                            decoded.append((char) Integer.parseInt(hex, 16));
                        } catch (NumberFormatException e) {
                            throw new ServerLoaderException("Плохой \\u" + hex + " в JSON");
                        }
                        pos[0] += 4;
                    }
                    default -> throw new ServerLoaderException("Плохая escape-последовательность JSON: \\"
                            + next);
                }
                continue;
            }
            if (c < 0x20) {
                throw new ServerLoaderException("Сырой управляющий символ в JSON-строке");
            }
            decoded.append(c);
            pos[0]++;
        }
        throw new ServerLoaderException("Незавершённая JSON-строка");
    }

    private static Token literal(String text, int[] pos, String literal, Kind kind) {
        if (!text.startsWith(literal, pos[0])) {
            throw new ServerLoaderException("Ожидался литерал " + literal);
        }
        int start = pos[0];
        pos[0] += literal.length();
        return new Token(start, pos[0], kind, literal);
    }

    private static Token number(String text, int[] pos) {
        int start = pos[0];
        if (text.charAt(pos[0]) == '-') {
            pos[0]++;
        }
        if (pos[0] >= text.length()) {
            throw new ServerLoaderException("Незавершённое JSON-число");
        }
        if (text.charAt(pos[0]) == '0') {
            pos[0]++;
        } else if (Character.isDigit(text.charAt(pos[0]))) {
            while (pos[0] < text.length() && Character.isDigit(text.charAt(pos[0]))) {
                pos[0]++;
            }
        } else {
            throw new ServerLoaderException("Плохое JSON-число");
        }
        if (pos[0] < text.length() && text.charAt(pos[0]) == '.') {
            pos[0]++;
            int digits = pos[0];
            while (pos[0] < text.length() && Character.isDigit(text.charAt(pos[0]))) {
                pos[0]++;
            }
            if (digits == pos[0]) {
                throw new ServerLoaderException("Плохое JSON-число: нет цифр после точки");
            }
        }
        if (pos[0] < text.length() && (text.charAt(pos[0]) == 'e'
                || text.charAt(pos[0]) == 'E')) {
            pos[0]++;
            if (pos[0] < text.length() && (text.charAt(pos[0]) == '+'
                    || text.charAt(pos[0]) == '-')) {
                pos[0]++;
            }
            int digits = pos[0];
            while (pos[0] < text.length() && Character.isDigit(text.charAt(pos[0]))) {
                pos[0]++;
            }
            if (digits == pos[0]) {
                throw new ServerLoaderException("Плохое JSON-число: нет цифр в экспоненте");
            }
        }
        return new Token(start, pos[0], Kind.NUMBER, text.substring(start, pos[0]));
    }

    private static PathValue pathValue(String text, Token token, String path) {
        int line = 1;
        for (int i = 0; i < token.start(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return new PathValue(path, token.start(), token.end(), token.kind(),
                token.decoded(), line);
    }

    private static void expect(String text, int[] pos, char expected) {
        skip(text, pos);
        if (pos[0] >= text.length() || text.charAt(pos[0]) != expected) {
            throw new ServerLoaderException("Ожидался символ '" + expected + "' в JSON");
        }
        pos[0]++;
    }

    private static void skip(String text, int[] pos) {
        while (pos[0] < text.length() && Character.isWhitespace(text.charAt(pos[0]))) {
            pos[0]++;
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать " + file + ": " + e.getMessage(), e);
        }
    }

    private static void validate(String content, Path file) {
        try {
            JsonParser.parseString(content);
        } catch (JsonSyntaxException e) {
            throw new ServerLoaderException("Битый JSON в " + file + ": " + e.getMessage());
        } catch (RuntimeException e) {
            throw new ServerLoaderException("Битый JSON в " + file + ": " + e.getMessage());
        }
    }
}

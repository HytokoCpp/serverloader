package io.serverloader.cli;

import java.io.PrintStream;
import java.util.List;

/** Единое оформление вывода: таблицы, галочки и предупреждения без ANSI, чтобы работало и в пайпах. */
public final class Console {

    private Console() {
    }

    public static void ok(String message) {
        System.out.println("  [ok] " + message);
    }

    public static void warn(String message) {
        System.out.println("  [!] " + message);
    }

    public static void problem(String message) {
        System.out.println("  [x] " + message);
    }

    public static void info(String message) {
        System.out.println("  " + message);
    }

    public static void line(String message) {
        System.out.println(message);
    }

    /** Простая таблица с выравниванием по левому краю; последний столбец без паддинга. */
    public static void table(List<String> headers, List<List<String>> rows) {
        int columns = headers.size();
        int[] widths = new int[columns];
        for (int i = 0; i < columns; i++) {
            widths[i] = headers.get(i).length();
        }
        for (List<String> row : rows) {
            for (int i = 0; i < Math.min(columns, row.size()); i++) {
                widths[i] = Math.max(widths[i], row.get(i) == null ? 0 : row.get(i).length());
            }
        }
        System.out.println(render(headers, widths));
        StringBuilder separator = new StringBuilder();
        for (int width : widths) {
            separator.append("-".repeat(width)).append("  ");
        }
        System.out.println(separator.toString().stripTrailing());
        for (List<String> row : rows) {
            System.out.println(render(row, widths));
        }
    }

    private static String render(List<String> values, int[] widths) {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < widths.length; i++) {
            String value = i < values.size() && values.get(i) != null ? values.get(i) : "";
            if (i == widths.length - 1) {
                line.append(value);
            } else {
                line.append(value).append(" ".repeat(Math.max(0, widths[i] - value.length()))).append("  ");
            }
        }
        return line.toString().stripTrailing();
    }

    public static PrintStream out() {
        return System.out;
    }
}

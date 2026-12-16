package io.serverloader.cli;

import java.io.PrintStream;
import java.util.List;

/** Единое оформление вывода: таблицы, галочки и цветные статусы в терминале, без ANSI в пайпах. */
public final class Console {

    private static final String RESET = "\u001b[0m";
    private static final String GREEN = "\u001b[32m";
    private static final String YELLOW = "\u001b[33m";
    private static final String RED = "\u001b[31m";

    private static boolean color = autoColor();

    private Console() {
    }

    /** Цвет включается только в терминале: NO_COLOR и перенаправление вывода его выключают. */
    public static boolean autoColor() {
        return System.console() != null
                && System.getenv("NO_COLOR") == null
                && !"dumb".equalsIgnoreCase(System.getenv("TERM"));
    }

    public static void setColor(boolean enabled) {
        color = enabled;
    }

    public static boolean color() {
        return color;
    }

    private static String paint(String text, String code) {
        return color ? code + text + RESET : text;
    }

    public static void ok(String message) {
        System.out.println("  " + paint("[ok]", GREEN) + " " + message);
    }

    public static void warn(String message) {
        System.out.println("  " + paint("[!]", YELLOW) + " " + message);
    }

    public static void problem(String message) {
        System.out.println("  " + paint("[x]", RED) + " " + message);
    }

    public static void error(String message) {
        System.err.println("Ошибка: " + paint(message, RED));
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

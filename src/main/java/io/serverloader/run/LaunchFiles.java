package io.serverloader.run;

import java.util.Locale;

/**
 * Forge и NeoForge с 1.17 ставят не один jar, а файл аргументов {@code libraries/.../unix_args.txt}
 * (на Windows — {@code win_args.txt}) с module-path и classpath. Такой сервер запускается
 * не через {@code -jar}, а через {@code java @файл}.
 */
public final class LaunchFiles {

    public static final String UNIX_ARGS = "unix_args.txt";
    public static final String WIN_ARGS = "win_args.txt";

    private LaunchFiles() {
    }

    public static boolean isArgsFile(String file) {
        return file != null && (file.endsWith(UNIX_ARGS) || file.endsWith(WIN_ARGS));
    }

    /** На Windows нужен файл с разделителем ';' в classpath, на остальных — unix_args.txt. */
    public static String platformArgsFile(String file) {
        if (file != null && file.endsWith(UNIX_ARGS) && isWindows()) {
            return file.substring(0, file.length() - UNIX_ARGS.length()) + WIN_ARGS;
        }
        return file;
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}

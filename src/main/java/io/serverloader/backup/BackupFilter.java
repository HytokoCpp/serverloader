package io.serverloader.backup;

import java.util.Locale;
import java.util.Set;

/**
 * Что не входит в бэкап: сам jar ядра, скачанные библиотеки, логи, кэш и манифест утилиты.
 * Мир, конфиги, плагины и моды входят целиком. Правило одно для создания и восстановления,
 * поэтому при restore эти же записи остаются от текущей папки.
 */
public final class BackupFilter {

    private static final Set<String> TOP_LEVEL = Set.of(
            "logs", "cache", "libraries", "versions", "bundler", "crash-reports");

    private BackupFilter() {
    }

    /** {@code relativePath} — путь внутри папки сервера с разделителями {@code /}. */
    public static boolean excluded(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return true;
        }
        String normalized = relativePath.replace('\\', '/');
        String[] parts = normalized.split("/");
        String top = parts[0];
        if (top.startsWith(".")) {
            return true;
        }
        if (TOP_LEVEL.contains(top)) {
            return true;
        }
        if (parts.length > 1) {
            return false;
        }
        if ("server.json".equals(top)) {
            return true;
        }
        return top.toLowerCase(Locale.ROOT).endsWith(".jar");
    }
}

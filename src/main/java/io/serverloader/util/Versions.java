package io.serverloader.util;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Сравнение версий Minecraft и загрузчиков. Версии бывают двух схем («1.21.11» и «26.4»),
 * поэтому сравниваются числовые сегменты, а суффиксы вроде {@code -pre3} или {@code -rc1}
 * считаются старее релиза с тем же числом.
 */
public final class Versions {

    private static final Pattern NUMBERS = Pattern.compile("^(\\d+(?:\\.\\d+)*)");

    private Versions() {
    }

    public static int compare(String left, String right) {
        List<Integer> leftParts = numbers(left);
        List<Integer> rightParts = numbers(right);
        int length = Math.max(leftParts.size(), rightParts.size());
        for (int i = 0; i < length; i++) {
            int a = i < leftParts.size() ? leftParts.get(i) : 0;
            int b = i < rightParts.size() ? rightParts.get(i) : 0;
            if (a != b) {
                return Integer.compare(a, b);
            }
        }
        boolean leftPre = isPrerelease(left);
        boolean rightPre = isPrerelease(right);
        if (leftPre != rightPre) {
            return leftPre ? -1 : 1;
        }
        return 0;
    }

    public static boolean isAtLeast(String version, String minimum) {
        return compare(version, minimum) >= 0;
    }

    public static boolean isStable(String version) {
        return !isPrerelease(version) && !version.toLowerCase(Locale.ROOT).contains("snapshot");
    }

    private static boolean isPrerelease(String version) {
        String lower = version.toLowerCase(Locale.ROOT);
        return lower.contains("pre") || lower.contains("rc") || lower.contains("snapshot")
                || lower.contains("beta") || lower.contains("alpha");
    }

    private static List<Integer> numbers(String version) {
        Matcher matcher = NUMBERS.matcher(version.trim());
        if (!matcher.find()) {
            return List.of(0);
        }
        String[] parts = matcher.group(1).split("\\.");
        return java.util.Arrays.stream(parts).map(part -> {
            try {
                return Integer.parseInt(part);
            } catch (NumberFormatException e) {
                return 0;
            }
        }).toList();
    }
}

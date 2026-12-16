package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import java.util.Locale;

/**
 * Память сервера в мегабайтах. Понимает «2G», «2048M», «2048» и диапазон «1G:2G»
 * (минимум:максимум), который превращается в -Xms/-Xmx.
 */
public record Memory(long minMb, long maxMb) {

    public static final Memory DEFAULT = new Memory(2048, 2048);

    public Memory {
        if (minMb <= 0 || maxMb <= 0) {
            throw new ServerLoaderException("Память должна быть положительной");
        }
        if (minMb > maxMb) {
            throw new ServerLoaderException("Минимальная память (" + minMb + "M) больше максимальной ("
                    + maxMb + "M)");
        }
        if (maxMb < 256) {
            throw new ServerLoaderException("Меньше 256M серверу не хватит: " + maxMb + "M");
        }
    }

    public static Memory parse(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT;
        }
        String trimmed = value.trim();
        int separator = trimmed.indexOf(':');
        if (separator > 0) {
            long min = single(trimmed.substring(0, separator));
            long max = single(trimmed.substring(separator + 1));
            return new Memory(min, max);
        }
        long mb = single(trimmed);
        return new Memory(mb, mb);
    }

    private static long single(String value) {
        String trimmed = value.trim().toUpperCase(Locale.ROOT).replace(" ", "");
        if (trimmed.isEmpty()) {
            throw new ServerLoaderException("Пустое значение памяти");
        }
        long multiplier = 1;
        char unit = trimmed.charAt(trimmed.length() - 1);
        if (unit == 'K') {
            multiplier = 1;
        } else if (unit == 'M') {
            multiplier = 1;
        } else if (unit == 'G') {
            multiplier = 1024;
        } else if (unit == 'T') {
            multiplier = 1024 * 1024;
        }
        String number = Character.isLetter(unit) ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        long parsed;
        try {
            parsed = Long.parseLong(number);
        } catch (NumberFormatException e) {
            throw new ServerLoaderException("Не понял память '" + value + "'. Примеры: 2G, 512M, 1G:2G");
        }
        if (unit == 'K') {
            return Math.max(1, parsed / 1024);
        }
        return parsed * multiplier;
    }

    public String maxHuman() {
        return human(maxMb);
    }

    public String minHuman() {
        return human(minMb);
    }

    public static String human(long mb) {
        if (mb % 1024 == 0) {
            return (mb / 1024) + "G";
        }
        return mb + "M";
    }

    @Override
    public String toString() {
        return minMb == maxMb ? minHuman() : minHuman() + ":" + maxHuman();
    }
}

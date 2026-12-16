package io.serverloader.util;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Контрольная сумма скачанного файла вместе с алгоритмом. Разные источники отдают разное:
 * Mojang — sha1, PaperMC — sha256, Purpur — md5, поэтому алгоритм всегда едет парой со значением
 * и попадает в манифест сервера.
 */
public record Checksum(Algorithm algorithm, String value) {

    public enum Algorithm {
        MD5("md5"),
        SHA1("sha1"),
        SHA256("sha256"),
        SHA512("sha512");

        private final String id;

        Algorithm(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Algorithm fromId(String id) {
            String normalized = id.trim().toLowerCase(Locale.ROOT);
            for (Algorithm algorithm : values()) {
                if (algorithm.id.equals(normalized)) {
                    return algorithm;
                }
            }
            throw new IllegalArgumentException("Неизвестный алгоритм контрольной суммы: " + id);
        }
    }

    public Checksum {
        if (algorithm == null) {
            throw new IllegalArgumentException("Алгоритм контрольной суммы обязателен");
        }
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Значение контрольной суммы обязательно");
        }
        value = value.trim().toLowerCase(Locale.ROOT);
    }

    public static Checksum sha256(String value) {
        return new Checksum(Algorithm.SHA256, value);
    }

    public static Checksum sha1(String value) {
        return new Checksum(Algorithm.SHA1, value);
    }

    public static Checksum sha512(String value) {
        return new Checksum(Algorithm.SHA512, value);
    }

    public static Checksum md5(String value) {
        return new Checksum(Algorithm.MD5, value);
    }

    public String compute(Path file) throws IOException {
        return switch (algorithm) {
            case MD5 -> Hashing.md5(file);
            case SHA1 -> Hashing.sha1(file);
            case SHA256 -> Hashing.sha256(file);
            case SHA512 -> Hashing.sha512(file);
        };
    }

    public boolean verify(Path file) throws IOException {
        return Hashing.matches(compute(file), value);
    }

    @Override
    public String toString() {
        return algorithm.id() + ":" + value;
    }
}

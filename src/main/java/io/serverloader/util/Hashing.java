package io.serverloader.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;

/**
 * Контрольные суммы скачанных файлов: Mojang отдаёт sha1, PaperMC — sha256.
 * Все значения сравниваются в нижнем регистре, чтобы hex из разных API был совместим.
 */
public final class Hashing {

    private Hashing() {
    }

    public static String sha1(Path file) throws IOException {
        return digest(file, "SHA-1");
    }

    public static String sha256(Path file) throws IOException {
        return digest(file, "SHA-256");
    }

    public static String sha1(byte[] data) {
        return digest(data, "SHA-1");
    }

    public static String sha256(byte[] data) {
        return digest(data, "SHA-256");
    }

    /** Сравнивает вычисленную сумму с ожидаемой без учёта регистра; пустая ожидаемая сумма — ошибка вызывающего. */
    public static boolean matches(String actual, String expected) {
        Objects.requireNonNull(actual, "actual");
        Objects.requireNonNull(expected, "expected");
        return actual.toLowerCase(Locale.ROOT).equals(expected.trim().toLowerCase(Locale.ROOT));
    }

    private static String digest(Path file, String algorithm) throws IOException {
        MessageDigest md = newDigest(algorithm);
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = Files.newInputStream(file)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                md.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static String digest(byte[] data, String algorithm) {
        return HexFormat.of().formatHex(newDigest(algorithm).digest(data));
    }

    private static MessageDigest newDigest(String algorithm) {
        try {
            return MessageDigest.getInstance(algorithm);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM не поддерживает " + algorithm, e);
        }
    }
}

package io.serverloader.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Проверка, что скачанный файл — действительно jar, а не Git LFS-указатель, HTML-заглушка
 * прокси или zip с маппингами. GitHub и Jenkins иногда отдают такое вместо ядра.
 */
public final class JarCheck {

    private JarCheck() {
    }

    public static boolean looksLikeZip(Path file) {
        if (!Files.isRegularFile(file)) {
            return false;
        }
        byte[] header = new byte[4];
        try (InputStream in = Files.newInputStream(file)) {
            if (in.read(header) < 4) {
                return false;
            }
        } catch (IOException e) {
            return false;
        }
        return header[0] == 'P' && header[1] == 'K' && (header[2] == 3 || header[2] == 5 || header[2] == 7);
    }

    /** Полная проверка: zip открывается и содержит манифест или хотя бы один класс. */
    public static boolean isValidJar(Path file) {
        if (!looksLikeZip(file)) {
            return false;
        }
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry manifest = zip.getEntry("META-INF/MANIFEST.MF");
            if (manifest != null) {
                return true;
            }
            return zip.stream().anyMatch(entry -> entry.getName().endsWith(".class"));
        } catch (IOException e) {
            return false;
        }
    }

    public static String describe(Path file) {
        long size;
        try {
            size = Files.size(file);
        } catch (IOException e) {
            size = -1;
        }
        return file.getFileName() + " (" + Text.bytes(size) + ")";
    }
}

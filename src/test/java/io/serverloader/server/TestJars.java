package io.serverloader.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Минимальные jar-файлы для проверки adopt: только те записи, которые читает сканер. */
final class TestJars {

    private TestJars() {
    }

    static Path write(Path file, Map<String, String> entries) throws IOException {
        Files.createDirectories(file.getParent());
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return file;
    }

    static Path paperclip(Path file, String core, String minecraft) throws IOException {
        return write(file, Map.of(
                "META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\r\nMain-Class: io.papermc.paperclip.Main\r\n\r\n",
                "META-INF/versions.list",
                "0123456789abcdef\t" + minecraft + "\t" + minecraft + "/" + core + "-" + minecraft + ".jar\n",
                "version.json",
                "{\"id\":\"" + minecraft + "\"}"));
    }

    static Path vanilla(Path file, String minecraft) throws IOException {
        return write(file, Map.of(
                "META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\r\nMain-Class: net.minecraft.bundler.Main\r\n\r\n",
                "META-INF/versions.list",
                "0123456789abcdef\t" + minecraft + "\t" + minecraft + "/server-" + minecraft + ".jar\n",
                "version.json",
                "{\"id\":\"" + minecraft + "\"}"));
    }

    static Path withManifest(Path file, String mainClass) throws IOException {
        return write(file, Map.of(
                "META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\r\nMain-Class: " + mainClass + "\r\n\r\n"));
    }
}

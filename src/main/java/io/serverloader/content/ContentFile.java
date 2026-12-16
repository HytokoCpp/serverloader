package io.serverloader.content;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Checksum;

/** Файл контента из любого источника: URL, имя, размер и опубликованный хеш. */
public record ContentFile(String url, String filename, long size, String algorithm, String hash) {

    public ContentFile {
        if (url == null || url.isBlank()) {
            throw new ServerLoaderException("У версии контента нет ссылки на скачивание");
        }
        if (filename == null || filename.isBlank()) {
            throw new ServerLoaderException("У версии контента нет имени файла");
        }
    }

    public Checksum checksum() {
        if (hash == null || hash.isBlank()) {
            throw new ServerLoaderException("Источник не отдал хеш для " + filename
                    + "; установка без проверки запрещена");
        }
        return "sha256".equalsIgnoreCase(algorithm)
                ? Checksum.sha256(hash) : Checksum.sha512(hash);
    }

    public static ContentFile modrinth(Modrinth.File file) {
        return new ContentFile(file.url(), file.filename(), file.size(), "sha512", file.sha512());
    }

    public static ContentFile hangar(Hangar.Download download) {
        return new ContentFile(download.url(), download.filename(), download.size(), "sha256",
                download.sha256());
    }
}

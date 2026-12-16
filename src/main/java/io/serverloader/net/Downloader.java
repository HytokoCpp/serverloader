package io.serverloader.net;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.AtomicFiles;
import io.serverloader.util.Checksum;
import io.serverloader.util.Text;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Скачивание с проверкой контрольной суммы и кэшем: файл сначала приезжает в {@code cache/},
 * проверяется там, и только потом попадает в папку сервера. Испорченная загрузка удаляется,
 * а не остаётся лежать рядом с рабочим jar.
 */
public final class Downloader {

    private final Http http;

    public Downloader(Http http) {
        this.http = http;
    }

    /**
     * Возвращает путь к проверенному файлу в кэше. Если такой файл уже есть и сумма совпадает,
     * сеть не трогается вовсе.
     */
    public Path fetch(String url, Checksum checksum, String fileName, Path cacheDir) {
        String safeName = sanitize(fileName);
        Path cached = checksum == null
                ? cacheDir.resolve("unverified-" + Integer.toHexString(url.hashCode()) + "-" + safeName)
                : cacheDir.resolve(checksum.algorithm().id() + "-" + checksum.value() + "-" + safeName);
        if (Files.isRegularFile(cached) && (checksum == null || verify(cached, checksum))) {
            return cached;
        }
        Path partial = cacheDir.resolve(safeName + ".part");
        try {
            Files.createDirectories(cacheDir);
            Files.deleteIfExists(partial);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось подготовить кэш " + cacheDir + ": " + e.getMessage(), e);
        }

        System.out.println("Скачивание " + safeName);
        if (checksum == null) {
            System.out.println("  источник не публикует контрольную сумму — файл не проверяется");
        }
        http.download(url, partial, -1, new ConsoleProgress(safeName));

        if (checksum != null && !verify(partial, checksum)) {
            String actual;
            try {
                actual = checksum.compute(partial);
            } catch (IOException e) {
                actual = "ошибка чтения: " + e.getMessage();
            }
            deleteQuietly(partial);
            throw new ServerLoaderException("Контрольная сумма не совпала для " + safeName
                    + ": ожидалась " + checksum + ", получена " + actual + ". Файл удалён, попробуйте ещё раз.");
        }
        try {
            AtomicFiles.move(partial, cached);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось сохранить файл в кэш: " + e.getMessage(), e);
        }
        return cached;
    }

    /** Проверенный файл из кэша копируется в папку сервера атомарно, уже без сети. */
    public void install(Path cachedFile, Path target) {
        try {
            AtomicFiles.copy(cachedFile, target);
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось записать " + target + ": " + e.getMessage(), e);
        }
    }

    public Path fetchAndInstall(String url, Checksum checksum, String fileName, Path cacheDir, Path target) {
        Path cached = fetch(url, checksum, fileName, cacheDir);
        install(cached, target);
        return target;
    }

    private static boolean verify(Path file, Checksum checksum) {
        try {
            return checksum.verify(file);
        } catch (IOException e) {
            return false;
        }
    }

    private static String sanitize(String fileName) {
        String name = Path.of(fileName).getFileName().toString();
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // ничего страшного: файл перезапишется
        }
    }

    /** Печатает проценты в одну строку и не спамит консоль при отсутствии терминала (например, в пайпе). */
    private static final class ConsoleProgress implements Http.ProgressReporter {

        private final String label;
        private final boolean interactive = System.console() != null;
        private int lastPercent = -1;

        private ConsoleProgress(String label) {
            this.label = label;
        }

        @Override
        public void update(long downloaded, long total) {
            if (!interactive) {
                return;
            }
            int percent = total > 0 ? (int) (downloaded * 100 / total) : -1;
            if (percent == lastPercent) {
                return;
            }
            lastPercent = percent;
            if (percent >= 0) {
                System.out.print("\r  " + label + " " + percent + "%");
            } else {
                System.out.print("\r  " + label + " " + Text.bytes(downloaded));
            }
            System.out.flush();
            if (percent >= 100) {
                System.out.println();
            }
        }
    }
}

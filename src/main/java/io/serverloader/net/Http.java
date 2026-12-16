package io.serverloader.net;

import io.serverloader.Version;
import io.serverloader.cli.ServerLoaderException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Тонкая обёртка над java.net.http: единый User-Agent, таймауты, повтор запросов при сетевых сбоях
 * и 5xx. Все ошибки заворачиваются в {@link ServerLoaderException} с понятным текстом, чтобы CLI
 * не показывал пользователю стектрейсы.
 */
public final class Http {

    private static final int MAX_ATTEMPTS = 3;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);
    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofMinutes(45);
    /** Сколько ждать хоть одного нового байта, прежде чем считать соединение мёртвым. */
    private static final Duration STALL_TIMEOUT = Duration.ofSeconds(45);

    private final HttpClient client;
    private final Duration requestTimeout;
    private final int maxAttempts;
    private final Duration retryDelay;

    public Http() {
        this(HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build(), REQUEST_TIMEOUT, MAX_ATTEMPTS, Duration.ofMillis(800));
    }

    Http(HttpClient client, Duration requestTimeout, int maxAttempts, Duration retryDelay) {
        this.client = client;
        this.requestTimeout = requestTimeout;
        this.maxAttempts = maxAttempts;
        this.retryDelay = retryDelay;
    }

    public String getString(String url) {
        ServerLoaderException last = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpResponse<String> response = client.send(
                        HttpRequest.newBuilder(URI.create(url))
                                .timeout(requestTimeout)
                                .header("User-Agent", userAgent())
                                .header("Accept", "application/json, */*")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return response.body();
                }
                String hint = describeStatus(status);
                last = new ServerLoaderException("Запрос " + url + " вернул HTTP " + status + hint);
                if (status < 500 && status != 429) {
                    throw last;
                }
            } catch (IOException e) {
                last = new ServerLoaderException("Сеть недоступна: " + url + " (" + e.getMessage() + ")", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ServerLoaderException("Запрос прерван: " + url, e);
            }
            sleepBeforeRetry(attempt);
        }
        throw last;
    }

    /** Скачивает файл целиком; при обрыве повторяет попытку с нуля, в целевой путь пишет только успешную версию. */
    public void download(String url, Path target, long expectedSize, ProgressReporter progress) {
        ServerLoaderException last = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpResponse<InputStream> response = client.send(
                        HttpRequest.newBuilder(URI.create(url))
                                .timeout(DOWNLOAD_TIMEOUT)
                                .header("User-Agent", userAgent())
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofInputStream());
                int status = response.statusCode();
                if (status < 200 || status >= 300) {
                    throw new ServerLoaderException("Скачивание " + url + " вернуло HTTP " + status
                            + describeStatus(status));
                }
                long total = response.headers().firstValueAsLong("Content-Length")
                        .orElse(expectedSize);
                Files.createDirectories(target.toAbsolutePath().getParent());
                try (InputStream in = response.body();
                     OutputStream out = Files.newOutputStream(target)) {
                    StallWatchdog watchdog = StallWatchdog.start(in, STALL_TIMEOUT);
                    try {
                        byte[] buffer = new byte[128 * 1024];
                        long downloaded = 0;
                        long lastReport = 0;
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            watchdog.touch();
                            out.write(buffer, 0, read);
                            downloaded += read;
                            if (progress != null && (downloaded - lastReport > 2L * 1024 * 1024
                                    || downloaded == total)) {
                                progress.update(downloaded, total);
                                lastReport = downloaded;
                            }
                        }
                        if (progress != null) {
                            progress.update(downloaded, total < 0 ? downloaded : total);
                        }
                    } finally {
                        watchdog.stop();
                    }
                }
                return;
            } catch (ServerLoaderException e) {
                last = e;
            } catch (IOException e) {
                last = new ServerLoaderException("Скачивание прервалось: " + url + " (" + e.getMessage() + ")", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ServerLoaderException("Скачивание прервано: " + url, e);
            }
            deleteQuietly(target);
            sleepBeforeRetry(attempt);
        }
        throw last;
    }

    /** Content-Length по HEAD: нужен плану update, чтобы показать вес загрузки без самой загрузки. */
    public OptionalLong contentLength(String url) {
        ServerLoaderException last = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpResponse<Void> response = client.send(
                        HttpRequest.newBuilder(URI.create(url))
                                .timeout(Duration.ofSeconds(30))
                                .header("User-Agent", userAgent())
                                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.discarding());
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    OptionalLong length = response.headers().firstValueAsLong("Content-Length");
                    return length;
                }
                last = new ServerLoaderException("Запрос " + url + " вернул HTTP " + status
                        + describeStatus(status));
                if (status < 500 && status != 429) {
                    return OptionalLong.empty();
                }
            } catch (IOException e) {
                last = new ServerLoaderException("Сеть недоступна: " + url + " (" + e.getMessage() + ")", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return OptionalLong.empty();
            }
            sleepBeforeRetry(attempt);
        }
        return OptionalLong.empty();
    }

    public Optional<String> getStringOrEmpty(String url) {
        try {
            return Optional.of(getString(url));
        } catch (ServerLoaderException e) {
            return Optional.empty();
        }
    }

    public static String userAgent() {
        return "ServerLoader/" + Version.VERSION + " (+https://github.com)";
    }

    private void sleepBeforeRetry(int attempt) {
        if (attempt >= maxAttempts) {
            return;
        }
        try {
            Thread.sleep(retryDelay.toMillis() * attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServerLoaderException("Ожидание повтора прервано", e);
        }
    }

    private static String describeStatus(int status) {
        return switch (status) {
            case 404 -> " (источник не знает такой версии или файл удалён)";
            case 410 -> " (API выведен из эксплуатации)";
            case 429 -> " (слишком много запросов, попробуйте позже)";
            default -> status >= 500 ? " (проблема на стороне источника)" : "";
        };
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // временный файл всё равно перезапишется следующей попыткой
        }
    }

    /**
     * Сторож зависшей загрузки: если поток не присылает байтов дольше timeout, соединение закрывается,
     * чтение падает с IOException, и {@link #download} повторяет попытку вместо бесконечного ожидания.
     */
    private static final class StallWatchdog {

        private final Thread thread;
        private volatile long lastActivity;
        private volatile boolean running = true;

        private StallWatchdog(InputStream stream, Duration timeout) {
            this.lastActivity = System.nanoTime();
            this.thread = new Thread(() -> {
                long limit = timeout.toNanos();
                while (running) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    if (running && System.nanoTime() - lastActivity > limit) {
                        try {
                            stream.close();
                        } catch (IOException ignored) {
                            // поток и так мёртв
                        }
                        return;
                    }
                }
            }, "serverloader-download-watchdog");
            this.thread.setDaemon(true);
        }

        static StallWatchdog start(InputStream stream, Duration timeout) {
            StallWatchdog watchdog = new StallWatchdog(stream, timeout);
            watchdog.thread.start();
            return watchdog;
        }

        void touch() {
            lastActivity = System.nanoTime();
        }

        void stop() {
            running = false;
            thread.interrupt();
        }
    }

    /** Прогресс скачивания в процентах; total может быть -1, если сервер не отдал Content-Length. */
    public interface ProgressReporter {
        void update(long downloaded, long total);
    }
}

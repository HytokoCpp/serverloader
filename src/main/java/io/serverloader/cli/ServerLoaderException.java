package io.serverloader.cli;

/** Ошибка, которую можно показать пользователю как есть, без стектрейса. */
public class ServerLoaderException extends RuntimeException {

    private final int exitCode;

    public ServerLoaderException(String message) {
        this(message, 1);
    }

    public ServerLoaderException(String message, int exitCode) {
        super(message);
        this.exitCode = exitCode;
    }

    public ServerLoaderException(String message, Throwable cause) {
        super(message, cause);
        this.exitCode = 1;
    }

    public int exitCode() {
        return exitCode;
    }
}

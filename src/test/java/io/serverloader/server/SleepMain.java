package io.serverloader.server;

/** Держит процесс живым, чтобы проверить отказ restore на запущенном сервере. */
public final class SleepMain {

    private SleepMain() {
    }

    public static void main(String[] args) throws InterruptedException {
        long millis = args.length == 0 ? 15_000 : Long.parseLong(args[0]);
        Thread.sleep(millis);
    }
}

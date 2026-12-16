package io.serverloader;

import io.serverloader.cli.ServerLoaderCli;

/** Точка входа для запуска из IDE: тот же CLI, что и в дистрибутиве. */
public final class Main {

    private Main() {
    }

    public static int run(String[] args) {
        return ServerLoaderCli.run(args);
    }

    public static void main(String[] args) {
        System.exit(run(args));
    }
}

package io.serverloader.server;

import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.JarCheck;
import java.nio.file.Path;

/** Проверка, что установленный файл — настоящий jar, а не заглушка или архив с маппингами. */
final class Jars {

    private Jars() {
    }

    static void require(Path file, String label) {
        if (JarCheck.isValidJar(file)) {
            return;
        }
        throw new ServerLoaderException("Файл не является jar: " + JarCheck.describe(file) + " (ядро " + label + ")."
                + "\nИсточник мог отдать Git LFS-указатель, HTML-заглушку или архив без манифеста."
                + " Файл можно посмотреть глазами: " + file);
    }
}

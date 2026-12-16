package io.serverloader;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Версия и происхождение сборки: version/commit/channel приходят из build-info.properties,
 * который Gradle заполняет при сборке. В архиве релиза channel=release, в dev-сборке — dev.
 */
public final class Version {

    public static final String VERSION;
    public static final String COMMIT;
    public static final String CHANNEL;

    static {
        Properties properties = new Properties();
        try (InputStream in = Version.class.getResourceAsStream("/build-info.properties")) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException ignored) {
            // без ресурса остаются значения по умолчанию
        }
        VERSION = properties.getProperty("version", "0.1.0");
        COMMIT = properties.getProperty("commit", "unknown");
        CHANNEL = properties.getProperty("channel", "dev");
    }

    private Version() {
    }

    public static String display() {
        return display(VERSION, COMMIT, CHANNEL);
    }

    static String display(String version, String commit, String channel) {
        boolean knownCommit = commit != null && !commit.isBlank() && !"unknown".equals(commit);
        if ("release".equals(channel)) {
            return version + (knownCommit ? " (" + commit + ", release)" : " (release)");
        }
        return version + (knownCommit ? " (" + commit + ")" : " (dev)");
    }
}

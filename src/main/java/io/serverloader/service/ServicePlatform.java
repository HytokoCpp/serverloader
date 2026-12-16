package io.serverloader.service;

import java.util.Locale;

/** Платформа автозапуска: systemd, launchd, schtasks или честное «не поддерживается». */
public enum ServicePlatform {

    LINUX("linux", "systemd"),
    MACOS("macos", "launchd"),
    WINDOWS("windows", "schtasks"),
    UNSUPPORTED("unsupported", "нет");

    private final String id;
    private final String manager;

    ServicePlatform(String id, String manager) {
        this.id = id;
        this.manager = manager;
    }

    public String id() {
        return id;
    }

    public String manager() {
        return manager;
    }

    public boolean supported() {
        return this != UNSUPPORTED;
    }

    public static ServicePlatform detect() {
        return detect(System.getProperty("os.name", ""));
    }

    static ServicePlatform detect(String osName) {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return WINDOWS;
        }
        if (os.contains("mac") || os.contains("darwin") || os.contains("osx")) {
            return MACOS;
        }
        if (os.contains("linux")) {
            return LINUX;
        }
        return UNSUPPORTED;
    }

    public static ServicePlatform fromId(String id) {
        for (ServicePlatform platform : values()) {
            if (platform.id.equals(id)) {
                return platform;
            }
        }
        return UNSUPPORTED;
    }
}

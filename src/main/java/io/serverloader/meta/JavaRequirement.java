package io.serverloader.meta;

import io.serverloader.util.Versions;

/**
 * Таблица «версия Minecraft → нужная Java». У Vanilla точное требование есть в version json,
 * остальные ядра своей таблицы не публикуют, поэтому берём зависимость из версии игры.
 * Velocity — не Minecraft-версия, для неё отдельные правила.
 */
public final class JavaRequirement {

    public static final int NEWEST_KNOWN = 25;

    private JavaRequirement() {
    }

    public static int forMinecraft(String version) {
        if (version == null) {
            return NEWEST_KNOWN;
        }
        if (Versions.isAtLeast(version, "26.0")) {
            return 25;
        }
        if (Versions.isAtLeast(version, "1.20.5")) {
            return 21;
        }
        if (Versions.isAtLeast(version, "1.18")) {
            return 17;
        }
        if (Versions.isAtLeast(version, "1.17")) {
            return 16;
        }
        return 8;
    }

    /** Прокси (Velocity, Waterfall, Travertine) не привязаны к версии игры так же, как сервера. */
    public static int forProxy(String version) {
        return forVelocity(version);
    }

    public static int forVelocity(String version) {
        if (version != null && Versions.isAtLeast(version, "4.0")) {
            return 21;
        }
        return 17;
    }
}

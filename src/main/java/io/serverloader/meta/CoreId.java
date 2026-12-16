package io.serverloader.meta;

import io.serverloader.cli.ServerLoaderException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Ядра, которые утилита умеет ставить в milestone 1. */
public enum CoreId {
    VANILLA("vanilla", "Vanilla", "официальный сервер Mojang"),
    PAPER("paper", "Paper", "оптимизированный форк, самая популярная замена ваниле"),
    PURPUR("purpur", "Purpur", "Paper с дополнительными настройками поведения"),
    FABRIC("fabric", "Fabric", "модлоадер Fabric (серверная сторона)"),
    VELOCITY("velocity", "Velocity", "прокси, который связывает несколько серверов");

    private final String id;
    private final String displayName;
    private final String description;

    CoreId(String id, String displayName, String description) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public String description() {
        return description;
    }

    public static List<CoreId> all() {
        return Arrays.asList(values());
    }

    public static Optional<CoreId> find(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(core -> core.id.equals(normalized)).findFirst();
    }

    public static CoreId require(String value) {
        return find(value).orElseThrow(() -> new ServerLoaderException(
                "Неизвестное ядро '" + value + "'. Доступны: " + String.join(", ", allIds())));
    }

    public static List<String> allIds() {
        return Arrays.stream(values()).map(CoreId::id).toList();
    }
}

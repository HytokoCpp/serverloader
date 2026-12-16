package io.serverloader.content;

import java.util.List;
import java.util.Optional;

/**
 * Куда и с какими загрузчиками ставить контент для конкретного ядра. Прокси не привязаны к версии
 * игры, поэтому для них версия Modrinth не фильтруется; гибриды и standalone пока не поддержаны.
 */
public record ContentTarget(String projectType, String folder, List<String> loaders,
                            boolean gameVersionRelevant, String label) {

    public static Optional<ContentTarget> forCore(String coreId) {
        if (coreId == null) {
            return Optional.empty();
        }
        return switch (coreId) {
            case "paper", "leaf", "leaves", "gale", "canvas", "lophine", "pufferfish" ->
                    Optional.of(plugin("plugins", List.of("paper", "spigot", "bukkit"), "Paper-совместимые плагины"));
            case "folia" -> Optional.of(plugin("plugins",
                    List.of("folia", "paper", "spigot", "bukkit"), "Folia-совместимые плагины"));
            case "purpur" -> Optional.of(plugin("plugins",
                    List.of("purpur", "paper", "spigot", "bukkit"), "Purpur-совместимые плагины"));
            case "spigot" -> Optional.of(plugin("plugins", List.of("spigot", "bukkit"), "Spigot-плагины"));
            case "craftbukkit" -> Optional.of(plugin("plugins", List.of("bukkit"), "Bukkit-плагины"));
            case "velocity" -> Optional.of(proxy("plugins", List.of("velocity"), "Velocity-плагины"));
            case "bungeecord" -> Optional.of(proxy("plugins", List.of("bungeecord"), "BungeeCord-плагины"));
            case "waterfall" -> Optional.of(proxy("plugins",
                    List.of("waterfall", "bungeecord"), "Waterfall-плагины"));
            case "travertine" -> Optional.of(proxy("plugins",
                    List.of("travertine", "bungeecord"), "Travertine-плагины"));
            case "fabric", "legacyfabric" -> Optional.of(mod("mods", List.of("fabric"), "Fabric-моды"));
            case "quilt" -> Optional.of(mod("mods", List.of("quilt", "fabric"), "Quilt-моды"));
            case "forge" -> Optional.of(mod("mods", List.of("forge"), "Forge-моды"));
            case "neoforge" -> Optional.of(mod("mods", List.of("neoforge"), "NeoForge-моды"));
            default -> Optional.empty();
        };
    }

    private static ContentTarget plugin(String folder, List<String> loaders, String label) {
        return new ContentTarget("plugin", folder, loaders, true, label);
    }

    private static ContentTarget proxy(String folder, List<String> loaders, String label) {
        return new ContentTarget("plugin", folder, loaders, false, label);
    }

    private static ContentTarget mod(String folder, List<String> loaders, String label) {
        return new ContentTarget("mod", folder, loaders, true, label);
    }
}

package io.serverloader.meta;

import io.serverloader.cli.ServerLoaderException;
import java.util.Arrays;
import java.util.Locale;

/**
 * Тип источника ядра. Провайдер выбирается по этому полю из каталога, а не по имени ядра,
 * поэтому новое ядро того же типа добавляется одной записью в JSON.
 */
public enum SourceType {
    MOJANG("mojang", "Mojang manifest"),
    PAPERMC_V3("papermc-v3", "PaperMC v3 API"),
    PURPUR("purpur", "Purpur API"),
    FABRIC("fabric", "Fabric meta + installer"),
    GITHUB_RELEASES("github-releases", "GitHub releases"),
    JENKINS("jenkins", "Jenkins"),
    STATIC_URL("static-url", "static URL"),
    ARTIFACT_URL("artifact-url", "прямая ссылка на последний файл"),
    SPONGE_MAVEN("sponge-maven", "Maven репозиторий"),
    MOHIST("mohist", "Mohist API"),
    MODRINTH("modrinth", "Modrinth"),
    FORGE_INSTALLER("forge-installer", "инсталлятор Forge/NeoForge"),
    BUILD_TOOLS("buildtools", "BuildTools (сборка)"),
    NONE("none", "нет источника");

    private final String id;
    private final String display;

    SourceType(String id, String display) {
        this.id = id;
        this.display = display;
    }

    public String id() {
        return id;
    }

    public String display() {
        return display;
    }

    public static SourceType require(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        String alias = switch (normalized) {
            case "fabric-meta" -> "fabric";
            case "purpur-api" -> "purpur";
            case "direct" -> "static-url";
            default -> normalized;
        };
        return Arrays.stream(values())
                .filter(type -> type.id.equals(alias))
                .findFirst()
                .orElseThrow(() -> new ServerLoaderException("Неизвестный sourceType '" + value
                        + "'. Известны: " + String.join(", ", Arrays.stream(values()).map(SourceType::id).toList())));
    }
}

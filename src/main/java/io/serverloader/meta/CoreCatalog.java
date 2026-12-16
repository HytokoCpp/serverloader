package io.serverloader.meta;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.serverloader.cli.ServerLoaderException;
import io.serverloader.util.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Каталог ядер из {@code cores.json} в ресурсах. Это единственное место, где перечислены
 * поддерживаемые ядра: провайдер выбирается по {@code sourceType}, а не по имени.
 */
public final class CoreCatalog {

    public static final String RESOURCE = "/cores.json";

    private final Map<String, CoreDefinition> cores;

    private CoreCatalog(Map<String, CoreDefinition> cores) {
        this.cores = cores;
    }

    public static CoreCatalog loadDefault() {
        return load(RESOURCE);
    }

    public static CoreCatalog load(String resource) {
        try (InputStream in = CoreCatalog.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new ServerLoaderException("Не найден каталог ядер " + resource
                        + " (ожидается src/main/resources/cores.json)");
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ServerLoaderException("Не удалось прочитать каталог ядер: " + e.getMessage(), e);
        }
    }

    public static CoreCatalog parse(String json) {
        JsonElement root = Json.parseAny(json);
        JsonArray array = root.isJsonArray() ? root.getAsJsonArray() : null;
        if (array == null) {
            throw new ServerLoaderException("Каталог ядер должен быть JSON-массивом записей");
        }
        Map<String, CoreDefinition> cores = new LinkedHashMap<>();
        for (JsonElement element : array) {
            CoreDefinition definition = CoreDefinition.parse(element.getAsJsonObject());
            if (cores.containsKey(definition.id())) {
                throw new ServerLoaderException("В каталоге два ядра с id '" + definition.id() + "'");
            }
            cores.put(definition.id(), definition);
        }
        if (cores.isEmpty()) {
            throw new ServerLoaderException("Каталог ядер пуст");
        }
        return new CoreCatalog(cores);
    }

    public List<CoreDefinition> all() {
        return List.copyOf(cores.values());
    }

    public Optional<CoreDefinition> find(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(cores.get(id.trim().toLowerCase(Locale.ROOT)));
    }

    public CoreDefinition require(String id) {
        return find(id).orElseThrow(() -> new ServerLoaderException(
                "Ядро '" + id + "' нет в каталоге. Доступны: " + String.join(", ", ids())));
    }

    public List<String> ids() {
        return List.copyOf(cores.keySet());
    }

    public List<CoreDefinition> family(String family) {
        return cores.values().stream().filter(core -> core.family().equals(family)).toList();
    }
}

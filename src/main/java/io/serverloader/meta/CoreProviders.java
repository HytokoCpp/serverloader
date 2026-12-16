package io.serverloader.meta;

import io.serverloader.meta.fabric.FabricProvider;
import io.serverloader.meta.mojang.MojangProvider;
import io.serverloader.meta.paper.PaperProvider;
import io.serverloader.meta.purpur.PurpurProvider;
import io.serverloader.net.Http;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Собирает провайдера по идентификатору ядра; единственное место, где известно, откуда что берётся. */
public final class CoreProviders {

    private final Map<CoreId, CoreProvider> providers;

    public CoreProviders(Http http) {
        this.providers = Map.of(
                CoreId.VANILLA, new MojangProvider(http),
                CoreId.PAPER, PaperProvider.paper(http),
                CoreId.PURPUR, new PurpurProvider(http),
                CoreId.FABRIC, new FabricProvider(http),
                CoreId.VELOCITY, PaperProvider.velocity(http));
    }

    public CoreProvider get(CoreId id) {
        CoreProvider provider = providers.get(id);
        if (provider == null) {
            throw new IllegalStateException("Нет провайдера для ядра " + id.id());
        }
        return provider;
    }

    public CoreProvider get(String id) {
        return get(CoreId.require(id));
    }

    public Map<CoreId, CoreProvider> all() {
        return providers.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                        (left, right) -> left, java.util.LinkedHashMap::new));
    }

    public static Function<CoreId, CoreProvider> fixed(CoreProviders providers) {
        return providers::get;
    }
}

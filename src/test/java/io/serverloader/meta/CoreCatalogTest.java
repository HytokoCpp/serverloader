package io.serverloader.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class CoreCatalogTest {

    private CoreCatalog catalog() {
        return CoreCatalog.loadDefault();
    }

    @Test
    void catalogLoadsAndHasExpectedCores() {
        CoreCatalog catalog = catalog();

        assertTrue(catalog.find("vanilla").isPresent());
        assertTrue(catalog.find("paper").isPresent());
        assertTrue(catalog.find("purpur").isPresent());
        assertTrue(catalog.find("fabric").isPresent());
        assertTrue(catalog.find("velocity").isPresent());
        assertTrue(catalog.ids().size() >= 10, "в каталоге должно быть не меньше десяти ядер");
    }

    @Test
    void everyCoreHasIdNameFamilySourceAndTemplate() {
        for (CoreDefinition core : catalog().all()) {
            assertTrue(core.id().matches("[a-z0-9][a-z0-9-]*"), "плохой id: " + core.id());
            assertFalse(core.name().isBlank(), "у " + core.id() + " нет имени");
            assertFalse(core.family().isBlank(), "у " + core.id() + " нет семейства");
            assertFalse(core.artifact().template().isBlank(), "у " + core.id() + " пустой artifact.template");
            assertFalse(core.notes() == null || core.notes().isBlank(), "у " + core.id() + " нет notes");
            assertFalse(core.docs() == null || core.docs().isBlank(), "у " + core.id() + " нет docs");
        }
    }

    @Test
    void idsAreUniqueAndKebabCase() {
        List<String> ids = catalog().ids();
        Set<String> unique = ids.stream().collect(Collectors.toSet());
        assertEquals(ids.size(), unique.size(), "id ядер дублируются");
        ids.forEach(id -> assertTrue(id.equals(id.toLowerCase()), "id в нижнем регистре: " + id));
    }

    @Test
    void everyCoreKnowsHowToResolveJava() {
        for (CoreDefinition core : catalog().all()) {
            int java = core.javaRequirement().resolve("1.21.11");
            assertTrue(java >= 8, "подозрительная Java " + java + " у " + core.id());
            if (core.family().equals("proxy")) {
                assertFalse(core.noGui(), "прокси " + core.id() + " не должен получать nogui");
            }
        }
    }

    @Test
    void buildToolsCoresAreMarkedAsRequiringBuild() {
        CoreCatalog catalog = catalog();

        assertTrue(catalog.require("spigot").requiresBuild());
        assertTrue(catalog.require("craftbukkit").requiresBuild());
        assertFalse(catalog.require("paper").requiresBuild());
    }

    @Test
    void sourceTypesAreImplemented() {
        for (CoreDefinition core : catalog().all()) {
            assertTrue(SourceType.require(core.sourceType().id()) == core.sourceType());
        }
        assertEquals("papermc-v3", SourceType.require("papermc-v3").id());
        assertThrows(RuntimeException.class, () -> SourceType.require("не-источник"));
    }

    @Test
    void duplicateIdsAreRejected() {
        String json = """
                [
                  {"id":"a","sourceType":"mojang","versions":{"url":"u"},"artifact":{"template":"t"}},
                  {"id":"a","sourceType":"mojang","versions":{"url":"u"},"artifact":{"template":"t"}}
                ]
                """;
        assertThrows(RuntimeException.class, () -> CoreCatalog.parse(json));
    }

    @Test
    void recordWithoutTemplateIsRejected() {
        String json = "[{\"id\":\"broken\",\"sourceType\":\"mojang\",\"versions\":{\"url\":\"u\"}}]";
        assertThrows(RuntimeException.class, () -> CoreCatalog.parse(json));
    }

    @Test
    void findingUnknownCoreListsAvailable() {
        RuntimeException error = assertThrows(RuntimeException.class, () -> catalog().require("neoforge"));
        assertTrue(error.getMessage().contains("paper"));
    }
}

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
        assertEquals(67, catalog.ids().size(), "в каталоге остались только проверенные ядра");
    }

    @Test
    void everyCoreHasIdNameFamilySourceAndTemplate() {
        for (CoreDefinition core : catalog().all()) {
            assertTrue(core.id().matches("[a-z0-9][a-z0-9-]*"), "плохой id: " + core.id());
            assertFalse(core.name().isBlank(), "у " + core.id() + " нет имени");
            assertFalse(core.family().isBlank(), "у " + core.id() + " нет семейства");
            if (core.available()) {
                assertFalse(core.artifact().template().isBlank(),
                        "у доступного ядра " + core.id() + " пустой artifact.template");
            }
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
        assertTrue(catalog.require("spigot").available(), "spigot теперь собирается BuildTools-ом");
        assertEquals(InstallKind.BUILD_TOOLS, catalog.require("spigot").install());
        assertEquals(InstallKind.FORGE_INSTALLER, catalog.require("forge").install());
        assertEquals(InstallKind.QUILT_INSTALLER, catalog.require("quilt").install());
        assertEquals(InstallKind.PROFILE_INSTALLER, catalog.require("legacyfabric").install());
    }

    @Test
    void waveBCoresAreAvailableWithInstallers() {
        CoreCatalog catalog = catalog();

        for (String id : List.of("quilt", "legacyfabric", "forge", "neoforge", "arclight", "crucible",
                "spigot", "craftbukkit")) {
            CoreDefinition core = catalog.require(id);
            assertTrue(core.available(), "ядро " + id + " волны B должно быть доступно");
            assertFalse(core.artifact().template().isBlank(), "у " + id + " нет шаблона артефакта");
        }
        for (String id : List.of("quilt", "legacyfabric", "forge", "neoforge", "spigot", "craftbukkit")) {
            assertFalse(catalog.require(id).install() == InstallKind.JAR,
                    "у " + id + " должен быть инсталлятор или локальная сборка");
        }
    }

    @Test
    void bungeeFamilyUsesJava17EvenWithCalendarVersions() {
        assertEquals(17, catalog().require("bungeecord").javaRequirement().resolve("26.1"));
        assertEquals(17, catalog().require("waterfall").javaRequirement().resolve("26.1"));
        assertEquals(17, catalog().require("travertine").javaRequirement().resolve("1.16"));
        assertEquals(25, catalog().require("velocity").javaRequirement().resolve("4.4.1"));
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
    void deadCoresAreMarkedAndExplained() {
        CoreDefinition dead = catalog().all().stream()
                .filter(core -> core.status() == CoreDefinition.Status.DEAD)
                .findFirst()
                .orElseThrow();

        assertFalse(dead.available());
        assertFalse(dead.notes() == null || dead.notes().isBlank(), "у мёртвого ядра должна быть причина");
    }

    @Test
    void findingUnknownCoreListsAvailable() {
        RuntimeException error = assertThrows(RuntimeException.class, () -> catalog().require("definitely-not-a-core"));
        assertTrue(error.getMessage().contains("paper"));
    }
}

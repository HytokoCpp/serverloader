package io.serverloader.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ContentTargetTest {

    @Test
    void paperFamilyUsesPluginsAndBukkitLoaders() {
        ContentTarget paper = ContentTarget.forCore("paper").orElseThrow();
        ContentTarget purpur = ContentTarget.forCore("purpur").orElseThrow();
        ContentTarget folia = ContentTarget.forCore("folia").orElseThrow();

        assertEquals("plugin", paper.projectType());
        assertEquals("plugins", paper.folder());
        assertEquals(List.of("paper", "spigot", "bukkit"), paper.loaders());
        assertTrue(paper.gameVersionRelevant());
        assertTrue(purpur.loaders().contains("purpur"));
        assertTrue(folia.loaders().contains("folia"));
        assertEquals("PAPER", paper.hangarPlatform());
        assertEquals("PAPER", purpur.hangarPlatform());
        assertEquals("PAPER", folia.hangarPlatform());
    }

    @Test
    void modloadersUseModsAndTheirOwnLoader() {
        ContentTarget fabric = ContentTarget.forCore("fabric").orElseThrow();
        ContentTarget quilt = ContentTarget.forCore("quilt").orElseThrow();
        ContentTarget forge = ContentTarget.forCore("forge").orElseThrow();
        ContentTarget neoforge = ContentTarget.forCore("neoforge").orElseThrow();

        assertEquals("mod", fabric.projectType());
        assertEquals("mods", fabric.folder());
        assertEquals(List.of("fabric"), fabric.loaders());
        assertEquals(List.of("quilt", "fabric"), quilt.loaders());
        assertEquals(List.of("forge"), forge.loaders());
        assertEquals(List.of("neoforge"), neoforge.loaders());
        assertFalse(fabric.hangarSupported());
    }

    @Test
    void proxiesUsePluginsButIgnoreGameVersion() {
        ContentTarget velocity = ContentTarget.forCore("velocity").orElseThrow();
        ContentTarget waterfall = ContentTarget.forCore("waterfall").orElseThrow();

        assertEquals("plugins", velocity.folder());
        assertEquals(List.of("velocity"), velocity.loaders());
        assertFalse(velocity.gameVersionRelevant());
        assertEquals(List.of("waterfall", "bungeecord"), waterfall.loaders());
        assertEquals("VELOCITY", velocity.hangarPlatform());
        assertEquals("WATERFALL", waterfall.hangarPlatform());
        assertTrue(velocity.hangarSupported());
    }

    @Test
    void hybridsAndStandaloneAreNotAutomatic() {
        assertTrue(ContentTarget.forCore("arclight").isEmpty());
        assertTrue(ContentTarget.forCore("vanilla").isEmpty());
        assertTrue(ContentTarget.forCore("nanolimbo").isEmpty());
    }
}

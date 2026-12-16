package com.drakescraft.suites.core.economy;

import com.drakescraft.suites.core.world.TownyRecipeGate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModeResolverTest {
    @Test
    void groupsOverworldNetherEndIntoSingleModality() {
        assertEquals("survival", ModeResolver.resolve("world"));
        assertEquals("survival", ModeResolver.resolve("world_nether"));
        assertEquals("survival", ModeResolver.resolve("world_the_end"));
        assertEquals("oneblock", ModeResolver.resolve("oneblock_world"));
        assertEquals("oneblock", ModeResolver.resolve("oneblock_world_nether"));
        assertEquals("towny", ModeResolver.resolve("towny_world"));
        assertEquals("towny", ModeResolver.resolve("towny_world_nether"));
        assertEquals("clasico", ModeResolver.resolve("clasico"));
    }

    @Test
    void enforcesPerModeShopQuotaAndTownyRecipeIsolation() {
        assertTrue(ModeResolver.isQuotaAllowed(19, 20));
        assertFalse(ModeResolver.isQuotaAllowed(20, 20));
        assertTrue(TownyRecipeGate.isTownyWorld("towny_world"));
        assertFalse(TownyRecipeGate.isTownyWorld("clasico"));
        assertFalse(TownyRecipeGate.isTownyWorld("world"));
    }
}

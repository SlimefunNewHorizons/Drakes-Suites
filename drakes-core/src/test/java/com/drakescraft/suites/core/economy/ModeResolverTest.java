package com.drakescraft.suites.core.economy;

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
        assertEquals("onechunk", ModeResolver.resolve("onechunk_world"));
        assertEquals("onechunk", ModeResolver.resolve("onechunk_world_nether"));
        assertEquals("clasico", ModeResolver.resolve("clasico"));
    }

    @Test
    void enforcesPerModeShopQuota() {
        assertTrue(ModeResolver.isQuotaAllowed(19, 20));
        assertFalse(ModeResolver.isQuotaAllowed(20, 20));
    }
}

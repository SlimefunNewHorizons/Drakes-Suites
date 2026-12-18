package com.drakescraft.suites.core.world;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlimefunWorldRestrictionListenerTest {

    private ServerMock server;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private static ItemStack itemWithPdc(String namespace, String key, String value) {
        ItemStack item = new ItemStack(Material.DIAMOND_SWORD);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(new NamespacedKey(namespace, key), PersistentDataType.STRING, value);
        item.setItemMeta(meta);
        return item;
    }

    @Test
    void blocksSlimefunAndCustomSurvivalItemsInClasicoAndTownyOnly() {
        SlimefunWorldFilter filter = new SlimefunWorldFilter(
                List.of("clasico", "clasico_nether", "towny_world", "towny_dev"),
                "<red>Blocked</red>");
        SlimefunWorldRestrictionListener listener = new SlimefunWorldRestrictionListener(filter);

        ItemStack sfItem = itemWithPdc("slimefun", "slimefun_item", "ELECTRIC_ORE_GRINDER");
        ItemStack bossItem = itemWithPdc("drakesbosses", "zeus_blade", "1");
        ItemStack customCraftingItem = itemWithPdc("customcrafting", "steel_ingot", "1");
        ItemStack vanilla = new ItemStack(Material.IRON_SWORD);

        World clasico = server.addSimpleWorld("clasico");
        World towny = server.addSimpleWorld("towny_world");
        World survival = server.addSimpleWorld("world");

        // Blocked in Clasico & Towny
        assertTrue(listener.isBlockedItem(clasico, sfItem));
        assertTrue(listener.isBlockedItem(towny, sfItem));
        assertTrue(listener.isBlockedItem(clasico, bossItem));
        assertTrue(listener.isBlockedItem(towny, bossItem));

        // Allowed in Survival
        assertFalse(listener.isBlockedItem(survival, sfItem));
        assertFalse(listener.isBlockedItem(survival, bossItem));

        // Vanilla and Towny Vanilla+ (CustomCrafting) remain allowed
        assertFalse(listener.isBlockedItem(clasico, vanilla));
        assertFalse(listener.isBlockedItem(towny, vanilla));
        assertFalse(listener.isBlockedItem(towny, customCraftingItem));
    }
}

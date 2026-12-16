package com.drakescraft.suites.core.world;

import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.Recipe;

import java.util.Locale;

/**
 * Prevents Towny-scoped custom recipes (e.g. towny:* namespace) from being crafted outside Towny worlds.
 */
public final class TownyRecipeGate implements Listener {

    public static boolean isTownyWorld(String worldName) {
        return worldName != null && worldName.toLowerCase(Locale.ROOT).startsWith("towny");
    }

    public static boolean isTownyRecipe(Recipe recipe) {
        if (!(recipe instanceof Keyed keyed)) return false;
        NamespacedKey key = keyed.getKey();
        return "towny".equalsIgnoreCase(key.getNamespace())
                || key.getKey().toLowerCase(Locale.ROOT).startsWith("towny_");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        if (!(event.getView().getPlayer() instanceof Player player)) return;
        if (isTownyRecipe(event.getRecipe()) && !isTownyWorld(player.getWorld().getName())) {
            event.getInventory().setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (isTownyRecipe(event.getRecipe()) && !isTownyWorld(player.getWorld().getName())) {
            event.setCancelled(true);
            player.sendMessage("§cEsta receta solo se puede usar dentro de la modalidad Towny.");
        }
    }
}

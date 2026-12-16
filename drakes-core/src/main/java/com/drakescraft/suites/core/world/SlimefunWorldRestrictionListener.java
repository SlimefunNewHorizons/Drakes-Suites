package com.drakescraft.suites.core.world;

import com.drakescraft.suites.core.pdc.SuiteItemPdcBridge;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Blocks placing, using, picking up, or moving Slimefun items in worlds where
 * Slimefun is strictly disabled (e.g. Survival Clasico, Towny).
 */
public class SlimefunWorldRestrictionListener implements Listener {

    private final SlimefunWorldFilter filter;

    public SlimefunWorldRestrictionListener(SlimefunWorldFilter filter) {
        this.filter = filter;
    }

    private boolean isBlockedSlimefun(World world, ItemStack item) {
        return world != null && !filter.isSlimefunAllowed(world) && SuiteItemPdcBridge.isSlimefunItem(item);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (isBlockedSlimefun(event.getBlock().getWorld(), event.getItemInHand())) {
            event.setCancelled(true);
            notifyPlayer(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (isBlockedSlimefun(player.getWorld(), event.getItem())) {
            event.setCancelled(true);
            notifyPlayer(player);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEntityPickupItem(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (isBlockedSlimefun(player.getWorld(), event.getItem().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (isBlockedSlimefun(player.getWorld(), event.getCurrentItem())
                || isBlockedSlimefun(player.getWorld(), event.getCursor())) {
            event.setCancelled(true);
            notifyPlayer(player);
        }
    }

    private void notifyPlayer(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        player.sendMessage(MiniMessage.miniMessage().deserialize(filter.getRestrictionMessage()));
    }
}

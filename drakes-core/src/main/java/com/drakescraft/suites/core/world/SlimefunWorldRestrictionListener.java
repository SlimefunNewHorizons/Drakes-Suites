package com.drakescraft.suites.core.world;

import com.drakescraft.suites.core.pdc.SuiteItemPdcBridge;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Blocks placing, using, attacking with, consuming, crafting, picking up, or moving
 * Slimefun and custom Survival-only plugin items in worlds where Slimefun is strictly
 * disabled (e.g. Survival Clasico, Towny).
 */
public class SlimefunWorldRestrictionListener implements Listener {

    private final SlimefunWorldFilter filter;

    public SlimefunWorldRestrictionListener(SlimefunWorldFilter filter) {
        this.filter = filter;
    }

    boolean isBlockedItem(World world, ItemStack item) {
        if (world == null || filter.isSlimefunAllowed(world) || item == null || item.getType().isAir()) {
            return false;
        }
        return SuiteItemPdcBridge.isSlimefunItem(item) || filter.hasBlockedCustomPdc(item);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (isBlockedItem(event.getBlock().getWorld(), event.getItemInHand())) {
            event.setCancelled(true);
            notifyPlayer(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (isBlockedItem(player.getWorld(), event.getItem())) {
            event.setCancelled(true);
            notifyPlayer(player);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEntityPickupItem(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (isBlockedItem(player.getWorld(), event.getItem().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (isBlockedItem(player.getWorld(), event.getCurrentItem())
                || isBlockedItem(player.getWorld(), event.getCursor())) {
            event.setCancelled(true);
            notifyPlayer(player);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) {
            return;
        }
        if (isBlockedItem(player.getWorld(), player.getInventory().getItemInMainHand())
                || isBlockedItem(player.getWorld(), player.getInventory().getItemInOffHand())) {
            event.setCancelled(true);
            notifyPlayer(player);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerItemConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        if (isBlockedItem(player.getWorld(), event.getItem())) {
            event.setCancelled(true);
            notifyPlayer(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareItemCraft(PrepareItemCraftEvent event) {
        World world = event.getView().getPlayer().getWorld();
        if (world == null || filter.isSlimefunAllowed(world)) {
            return;
        }
        if (isBlockedItem(world, event.getInventory().getResult())) {
            event.getInventory().setResult(null);
            return;
        }
        for (ItemStack ingredient : event.getInventory().getMatrix()) {
            if (isBlockedItem(world, ingredient)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryMoveItem(InventoryMoveItemEvent event) {
        Location loc = event.getDestination().getLocation();
        if (loc == null) {
            loc = event.getSource().getLocation();
        }
        if (loc != null && isBlockedItem(loc.getWorld(), event.getItem())) {
            event.setCancelled(true);
        }
    }

    private void notifyPlayer(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        player.sendMessage(MiniMessage.miniMessage().deserialize(filter.getRestrictionMessage()));
    }
}

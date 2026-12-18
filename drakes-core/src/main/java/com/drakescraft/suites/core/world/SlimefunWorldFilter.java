package com.drakescraft.suites.core.world;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * World restriction filter for Slimefun and custom Survival-only plugin items.
 * Ensures Vanilla (Clasico) and Vanilla+ (Towny) worlds stay isolated from Slimefun
 * and custom Survival plugin items while preserving vanilla items and Towny Vanilla+ plugins
 * (e.g. CustomCrafting, EliteEnchantments).
 */
public class SlimefunWorldFilter {

    public static final Set<String> DEFAULT_BLOCKED_PDC_NAMESPACES = Set.of(
            "slimefun",
            "odysseia",
            "drakesbosses",
            "drakesarcana",
            "diosesdrakes",
            "drakescrates",
            "drakestech",
            "drakesmagic",
            "drakesbio",
            "drakescombat",
            "drakesgenerators",
            "multiversecreatures"
    );

    private final Set<String> disabledWorlds = new HashSet<>();
    private final Set<String> blockedPdcNamespaces = new HashSet<>(DEFAULT_BLOCKED_PDC_NAMESPACES);
    private String restrictionMessage = "<red>❌ Slimefun and custom Survival items are strictly disabled in this game mode.</red>";

    public SlimefunWorldFilter() {
    }

    public SlimefunWorldFilter(List<String> worlds, String message) {
        setDisabledWorlds(worlds);
        if (message != null && !message.isEmpty()) {
            this.restrictionMessage = message;
        }
    }

    public void reload(FileConfiguration config) {
        disabledWorlds.clear();
        blockedPdcNamespaces.clear();
        blockedPdcNamespaces.addAll(DEFAULT_BLOCKED_PDC_NAMESPACES);
        if (config != null) {
            List<String> list = config.getStringList("slimefun.disabled-worlds");
            setDisabledWorlds(list);
            List<String> extraNs = config.getStringList("slimefun.blocked-pdc-namespaces");
            if (!extraNs.isEmpty()) {
                blockedPdcNamespaces.clear();
                for (String ns : extraNs) {
                    if (ns != null && !ns.trim().isEmpty()) {
                        blockedPdcNamespaces.add(ns.trim().toLowerCase(Locale.ROOT));
                    }
                }
            }
            this.restrictionMessage = config.getString("slimefun.restriction-message", this.restrictionMessage);
        }
    }

    public void setDisabledWorlds(List<String> worlds) {
        disabledWorlds.clear();
        if (worlds != null) {
            for (String w : worlds) {
                if (w != null && !w.trim().isEmpty()) {
                    disabledWorlds.add(w.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
    }

    public boolean isSlimefunAllowed(World world) {
        if (world == null) {
            return true;
        }
        return isSlimefunAllowed(world.getName());
    }

    public boolean isSlimefunAllowed(Location location) {
        if (location == null || location.getWorld() == null) {
            return true;
        }
        return isSlimefunAllowed(location.getWorld().getName());
    }

    public boolean isSlimefunAllowed(String worldName) {
        if (worldName == null) {
            return true;
        }
        return !disabledWorlds.contains(worldName.toLowerCase(Locale.ROOT));
    }

    /**
     * Checks whether the item carries a PersistentDataContainer key belonging to a blocked
     * custom Survival plugin namespace. Pure vanilla items and Towny Vanilla+ plugins
     * (customcrafting, wolfyutilities, eliteenchantments, towny, protectionstones) return false.
     */
    public boolean hasBlockedCustomPdc(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        for (NamespacedKey key : meta.getPersistentDataContainer().getKeys()) {
            if (blockedPdcNamespaces.contains(key.getNamespace().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public Set<String> getDisabledWorlds() {
        return Collections.unmodifiableSet(disabledWorlds);
    }

    public Set<String> getBlockedPdcNamespaces() {
        return Collections.unmodifiableSet(blockedPdcNamespaces);
    }

    public String getRestrictionMessage() {
        return restrictionMessage;
    }
}

package com.drakescraft.suites.core.economy;

import java.util.Locale;

/** Resolves a world name (overworld/nether/end/dimensions) to a single modality key. */
public final class ModeResolver {
    private ModeResolver() {}

    public static String resolve(String worldName) {
        if (worldName == null || worldName.isBlank()) return "unknown";
        String w = worldName.toLowerCase(Locale.ROOT);
        if (w.equals("clasico") || w.equals("clasico_nether") || w.equals("clasico_the_end")
                || w.startsWith("world_clasico")) return "clasico";
        if (w.startsWith("oneblock_world")) return "oneblock";
        if (w.startsWith("bskyblock_world")) return "skyblock";
        if (w.startsWith("onechunk_world")) return "onechunk";
        if (w.startsWith("towny")) return "towny";
        if (w.startsWith("laboratorio") || w.startsWith("world_lab")) return "laboratorio";
        if (w.equals("spawnwarps")) return "lobby";
        if (w.equals("world") || w.equals("overworld")
                || w.equals("world_nether") || w.equals("the_nether")
                || w.equals("world_the_end") || w.equals("the_end")
                || w.equals("dimensionalhome") || w.equals("smallspace") || w.equals("mvgam_casino")
                || w.startsWith("galactifun_") || w.startsWith("world_galactifun_")) return "survival";
        return w;
    }

    public static boolean isQuotaAllowed(int currentModeShopCount, int modeLimit) {
        return modeLimit < 0 || currentModeShopCount < modeLimit;
    }
}

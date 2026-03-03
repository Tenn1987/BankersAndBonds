package com.brandon.bankersandbonds.bab;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;

/**
 * Reflection-only hook into BurgsAndBanners.
 * Avoids compile-time dependency.
 */
public final class BabHook {

    private final Plugin bab;
    private Object burgManager;

    private Method getBurgAt;               // BurgManager#getBurgAt(Location)
    private Method getMoneychangerFeeRate;  // Burg#getMoneychangerFeeRate()
    private Method getTreasuryUuid;         // Burg#getTreasuryUuid()
    private Method getName;                 // Burg#getName()

    // NEW: Burg#creditTreasury(String,long)
    private Method creditTreasury;

    private boolean available;

    public BabHook() {
        this.bab = Bukkit.getPluginManager().getPlugin("BurgsAndBanners");
        if (bab == null) { available = false; return; }

        try {
            // Plugin main class should have getBurgManager()
            Method getBurgManager = bab.getClass().getMethod("getBurgManager");
            burgManager = getBurgManager.invoke(bab);

            // BurgManager#getBurgAt(Location)
            getBurgAt = burgManager.getClass().getMethod("getBurgAt", Location.class);

            Class<?> burgClass = Class.forName("com.brandon.burgsbanners.burg.Burg");
            getMoneychangerFeeRate = burgClass.getMethod("getMoneychangerFeeRate");
            getTreasuryUuid = burgClass.getMethod("getTreasuryUuid");
            getName = burgClass.getMethod("getName");

            // ✅ FIX: this must be inside the try, after burgClass exists
            creditTreasury = burgClass.getMethod("creditTreasury", String.class, long.class);

            available = true;
        } catch (Throwable t) {
            available = false;
        }
    }

    public boolean isAvailable() {
        return available;
    }

    public Optional<BurgInfo> burgInfoAt(Location loc) {
        if (!available || loc == null) return Optional.empty();
        try {
            Object burg = getBurgAt.invoke(burgManager, loc);
            if (burg == null) return Optional.empty();

            double mcfee = (double) getMoneychangerFeeRate.invoke(burg);
            UUID treasuryId = (UUID) getTreasuryUuid.invoke(burg);
            String name = (String) getName.invoke(burg);

            return Optional.of(new BurgInfo(name, mcfee, treasuryId));
        } catch (Throwable t) {
            return Optional.empty();
        }
    }

    /**
     * Credits the burg treasury ledger (NOT physical coins).
     * Returns false if BaB isn't available, no burg at location, or reflection fails.
     */
    public boolean depositMcFee(Location loc, String currencyCode, long amount) {
        if (!available || loc == null || currencyCode == null || amount <= 0) return false;
        if (creditTreasury == null) return false;

        try {
            Object burg = getBurgAt.invoke(burgManager, loc);
            if (burg == null) return false;

            creditTreasury.invoke(burg, currencyCode.toUpperCase(), amount);
            return true;

        } catch (Throwable t) {
            return false;
        }
    }

    public record BurgInfo(String name, double mcfeePct, UUID treasuryId) {}
}
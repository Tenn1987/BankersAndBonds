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

    public record BurgInfo(String name, double mcfeePct, UUID treasuryId) {}
}

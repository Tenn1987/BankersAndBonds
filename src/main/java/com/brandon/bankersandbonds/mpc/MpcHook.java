package com.brandon.bankersandbonds.mpc;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Reflection-only hook into MultiPolarCurrency.
 * Avoids compile-time dependency.
 */
public final class MpcHook {

    private final Plugin mpc;

    private boolean available;

    private Object currencyManager;
    private Object exchangeService;
    private Object walletService;

    // CurrencyManager methods
    private Method cm_all;
    private Method cm_getCurrency; // (String)

    // ExchangeService methods
    private Method ex_rate;        // (String)

    // WalletService methods (optional touch)
    private Method ws_touch;       // (UUID, String)  optional
    private Method ws_deposit;     // (UUID, String, long)

    // Currency methods
    private Method cur_code;       // code()
    private Method cur_enabled;    // enabled()

    // PhysicalCurrencyFactory static
    private Method pcf_removeCurrencyFromInventory; // (JavaPlugin/Plugin, Player, String, long)
    private Method pcf_createPhysical;              // (JavaPlugin/Plugin, Currency, long)

    public MpcHook(JavaPlugin bankersAndBondsPlugin) {
        this.mpc = Bukkit.getPluginManager().getPlugin("MultiPolarCurrency");
        if (mpc == null) {
            this.available = false;
            return;
        }

        try {
            // Try to get services from MPC plugin (method first, then field)
            this.currencyManager = tryGetterOrField(mpc, "getCurrencyManager", "currencyManager");
            this.exchangeService = tryGetterOrField(mpc, "getExchangeService", "exchangeService");
            this.walletService = tryGetterOrField(mpc, "getWalletService", "walletService");

            if (currencyManager == null || exchangeService == null || walletService == null) {
                available = false;
                return;
            }

            // Reflect CurrencyManager methods
            cm_all = currencyManager.getClass().getMethod("all");
            cm_getCurrency = currencyManager.getClass().getMethod("getCurrency", String.class);

            // Reflect ExchangeService method
            ex_rate = exchangeService.getClass().getMethod("rate", String.class);

            // Reflect WalletService methods
            // deposit(UUID, String, long) is required
            ws_deposit = walletService.getClass().getMethod("deposit", UUID.class, String.class, long.class);
            // touch(UUID, String) is optional
            try {
                ws_touch = walletService.getClass().getMethod("touch", UUID.class, String.class);
            } catch (NoSuchMethodException ignored) {
                ws_touch = null;
            }

            // Reflect Currency class methods (from objects returned by CurrencyManager)
            Class<?> currencyClass = Class.forName("com.brandon.multipolarcurrency.economy.currency.Currency");
            cur_code = currencyClass.getMethod("code");
            cur_enabled = currencyClass.getMethod("enabled");

            // Reflect PhysicalCurrencyFactory static methods
            Class<?> pcfClass = Class.forName("com.brandon.multipolarcurrency.economy.currency.PhysicalCurrencyFactory");

            // Signatures vary by MPC versions; try JavaPlugin first then Plugin.
            try {
                pcf_removeCurrencyFromInventory = pcfClass.getMethod(
                        "removeCurrencyFromInventory",
                        JavaPlugin.class, Player.class, String.class, long.class
                );
                pcf_createPhysical = pcfClass.getMethod(
                        "createPhysical",
                        JavaPlugin.class, currencyClass, long.class
                );
            } catch (NoSuchMethodException e) {
                pcf_removeCurrencyFromInventory = pcfClass.getMethod(
                        "removeCurrencyFromInventory",
                        Plugin.class, Player.class, String.class, long.class
                );
                pcf_createPhysical = pcfClass.getMethod(
                        "createPhysical",
                        Plugin.class, currencyClass, long.class
                );
            }

            available = true;
        } catch (Throwable t) {
            available = false;
        }
    }

    public boolean isAvailable() {
        return available;
    }

    /** List enabled currency codes (uppercased). */
    public List<String> listEnabledCurrencyCodes() {
        if (!available) return List.of();

        try {
            Object allObj = cm_all.invoke(currencyManager);
            if (!(allObj instanceof Collection<?> coll)) return List.of();

            List<String> out = new ArrayList<>();
            for (Object c : coll) {
                if (c == null) continue;
                boolean enabled = (boolean) cur_enabled.invoke(c);
                if (!enabled) continue;
                String code = (String) cur_code.invoke(c);
                if (code != null && !code.isBlank()) out.add(code.toUpperCase(Locale.ROOT));
            }
            return out;
        } catch (Throwable t) {
            return List.of();
        }
    }

    /** 1 CODE == X reference units (same as MPC ExchangeService#rate). */
    public double rate(String code) {
        if (!available || code == null) return 0.0;
        try {
            Object r = ex_rate.invoke(exchangeService, code.toLowerCase(Locale.ROOT));
            return (r instanceof Number n) ? n.doubleValue() : 0.0;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /** Removes physical currency items. Returns units removed. */
    public long removePhysical(Player player, String code, long units) {
        if (!available || player == null || code == null || units <= 0) return 0;
        try {
            Object removed = pcf_removeCurrencyFromInventory.invoke(
                    null,
                    mpc,
                    player,
                    code.toLowerCase(Locale.ROOT),
                    units
            );
            return (removed instanceof Number n) ? n.longValue() : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Gives physical currency items for CODE amount. */
    public boolean givePhysical(Player player, String code, long units) {
        if (!available || player == null || code == null || units <= 0) return false;

        try {
            Object curOpt = cm_getCurrency.invoke(currencyManager, code.toLowerCase(Locale.ROOT));

            // Optional<Currency>
            if (!(curOpt instanceof Optional<?> opt) || opt.isEmpty()) return false;
            Object currencyObj = opt.get();

            Object listObj = pcf_createPhysical.invoke(null, mpc, currencyObj, units);
            if (!(listObj instanceof List<?> items)) return false;

            for (Object o : items) {
                if (o instanceof ItemStack stack) {
                    player.getInventory().addItem(stack);
                }
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Deposits into an MPC wallet (treasury). Amount is in currency units (not reference units). */
    public boolean depositWallet(UUID walletId, String code, long units) {
        if (!available || walletId == null || code == null || units <= 0) return false;

        try {
            // ensure wallet + currency entry exist (if supported)
            if (ws_touch != null) {
                ws_touch.invoke(walletService, walletId, code.toUpperCase(Locale.ROOT));
            }

            Object ok = ws_deposit.invoke(walletService, walletId, code.toUpperCase(Locale.ROOT), units);
            return (ok instanceof Boolean b) && b;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Object tryGetterOrField(Plugin plugin, String getterName, String fieldName) {
        try {
            Method m = plugin.getClass().getMethod(getterName);
            return m.invoke(plugin);
        } catch (Throwable ignored) { }

        try {
            Field f = plugin.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.get(plugin);
        } catch (Throwable ignored) { }

        return null;
    }
}

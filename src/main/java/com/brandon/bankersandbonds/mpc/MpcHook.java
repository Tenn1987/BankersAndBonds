package com.brandon.bankersandbonds.mpc;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Reflection-only hook into MultiPolarCurrency.
 * Avoids a compile-time dependency.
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
    private Method ex_rate;           // (String)
    private Method ex_recordPressure; // (String, double)

    // WalletService methods
    private Method ws_touch;   // (UUID, String), optional
    private Method ws_deposit; // (UUID, String, long)

    // Currency methods
    private Method cur_code;    // code()
    private Method cur_enabled; // enabled()

    // PhysicalCurrencyFactory static methods
    private Method pcf_removeCurrencyFromInventory;
    private Method pcf_createPhysical;

    public MpcHook(JavaPlugin bankersAndBondsPlugin) {
        this.mpc = Bukkit.getPluginManager().getPlugin("MultiPolarCurrency");

        if (mpc == null) {
            this.available = false;
            bankersAndBondsPlugin.getLogger().warning(
                    "MultiPolarCurrency was not found."
            );
            return;
        }

        try {
            this.currencyManager = tryGetterOrField(
                    mpc,
                    "getCurrencyManager",
                    "currencyManager"
            );
            this.exchangeService = tryGetterOrField(
                    mpc,
                    "getExchangeService",
                    "exchangeService"
            );
            this.walletService = tryGetterOrField(
                    mpc,
                    "getWalletService",
                    "walletService"
            );

            if (currencyManager == null
                    || exchangeService == null
                    || walletService == null) {

                this.available = false;
                bankersAndBondsPlugin.getLogger().warning(
                        "MultiPolarCurrency services could not be resolved."
                );
                return;
            }

            cm_all = currencyManager.getClass().getMethod("all");
            cm_getCurrency = currencyManager.getClass().getMethod(
                    "getCurrency",
                    String.class
            );

            ex_rate = exchangeService.getClass().getMethod(
                    "rate",
                    String.class
            );
            ex_recordPressure = exchangeService.getClass().getMethod(
                    "recordPressure",
                    String.class,
                    double.class
            );

            ws_deposit = walletService.getClass().getMethod(
                    "deposit",
                    UUID.class,
                    String.class,
                    long.class
            );

            try {
                ws_touch = walletService.getClass().getMethod(
                        "touch",
                        UUID.class,
                        String.class
                );
            } catch (NoSuchMethodException ignored) {
                ws_touch = null;
            }

            Class<?> currencyClass = Class.forName(
                    "com.brandon.multipolarcurrency.economy.currency.Currency"
            );

            cur_code = currencyClass.getMethod("code");
            cur_enabled = currencyClass.getMethod("enabled");

            Class<?> pcfClass = Class.forName(
                    "com.brandon.multipolarcurrency.economy.currency."
                            + "PhysicalCurrencyFactory"
            );

            try {
                pcf_removeCurrencyFromInventory = pcfClass.getMethod(
                        "removeCurrencyFromInventory",
                        JavaPlugin.class,
                        Player.class,
                        String.class,
                        long.class
                );
                pcf_createPhysical = pcfClass.getMethod(
                        "createPhysical",
                        JavaPlugin.class,
                        currencyClass,
                        long.class
                );
            } catch (NoSuchMethodException javaPluginSignatureMissing) {
                pcf_removeCurrencyFromInventory = pcfClass.getMethod(
                        "removeCurrencyFromInventory",
                        Plugin.class,
                        Player.class,
                        String.class,
                        long.class
                );
                pcf_createPhysical = pcfClass.getMethod(
                        "createPhysical",
                        Plugin.class,
                        currencyClass,
                        long.class
                );
            }

            this.available = true;
        } catch (Throwable t) {
            this.available = false;

            bankersAndBondsPlugin.getLogger().severe(
                    "Failed to hook MultiPolarCurrency: "
                            + t.getClass().getSimpleName()
                            + ": "
                            + t.getMessage()
            );
        }
    }

    public boolean isAvailable() {
        return available;
    }

    public List<String> listEnabledCurrencyCodes() {
        if (!available) {
            return List.of();
        }

        try {
            Object allObj = cm_all.invoke(currencyManager);

            if (!(allObj instanceof Collection<?> currencies)) {
                return List.of();
            }

            List<String> out = new ArrayList<>();

            for (Object currency : currencies) {
                if (currency == null) {
                    continue;
                }

                boolean enabled = (boolean) cur_enabled.invoke(currency);

                if (!enabled) {
                    continue;
                }

                String code = (String) cur_code.invoke(currency);

                if (code != null && !code.isBlank()) {
                    out.add(code.toUpperCase(Locale.ROOT));
                }
            }

            return out;
        } catch (Throwable t) {
            return List.of();
        }
    }

    /**
     * Returns the MPC rate:
     * 1 CODE == X reference units.
     */
    public double rate(String code) {
        if (!available || code == null || code.isBlank()) {
            return 0.0;
        }

        try {
            Object result = ex_rate.invoke(
                    exchangeService,
                    code.toUpperCase(Locale.ROOT)
            );

            return result instanceof Number number
                    ? number.doubleValue()
                    : 0.0;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /**
     * Positive delta = upward pressure.
     * Negative delta = downward pressure.
     */
    public boolean recordPressure(String code, double delta) {
        if (!available || code == null || code.isBlank()) {
            return false;
        }

        if (!Double.isFinite(delta) || delta == 0.0) {
            return false;
        }

        try {
            ex_recordPressure.invoke(
                    exchangeService,
                    code.toUpperCase(Locale.ROOT),
                    delta
            );
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public long removePhysical(
            Player player,
            String code,
            long units
    ) {
        if (!available
                || player == null
                || code == null
                || code.isBlank()
                || units <= 0) {

            return 0;
        }

        try {
            Object removed = pcf_removeCurrencyFromInventory.invoke(
                    null,
                    mpc,
                    player,
                    code.toUpperCase(Locale.ROOT),
                    units
            );

            return removed instanceof Number number
                    ? number.longValue()
                    : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }

    public boolean givePhysical(
            Player player,
            String code,
            long units
    ) {
        if (!available
                || player == null
                || code == null
                || code.isBlank()
                || units <= 0) {

            return false;
        }

        try {
            Object currencyOptional = cm_getCurrency.invoke(
                    currencyManager,
                    code.toUpperCase(Locale.ROOT)
            );

            if (!(currencyOptional instanceof Optional<?> optional)
                    || optional.isEmpty()) {

                return false;
            }

            Object currency = optional.get();

            Object created = pcf_createPhysical.invoke(
                    null,
                    mpc,
                    currency,
                    units
            );

            if (!(created instanceof List<?> items)) {
                return false;
            }

            for (Object object : items) {
                if (!(object instanceof ItemStack stack)) {
                    continue;
                }

                player.getInventory()
                        .addItem(stack)
                        .values()
                        .forEach(leftover ->
                                player.getWorld().dropItemNaturally(
                                        player.getLocation(),
                                        leftover
                                )
                        );
            }

            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean depositWallet(
            UUID walletId,
            String code,
            long units
    ) {
        if (!available
                || walletId == null
                || code == null
                || code.isBlank()
                || units <= 0) {

            return false;
        }

        try {
            String normalizedCode = code.toUpperCase(Locale.ROOT);

            if (ws_touch != null) {
                ws_touch.invoke(
                        walletService,
                        walletId,
                        normalizedCode
                );
            }

            Object result = ws_deposit.invoke(
                    walletService,
                    walletId,
                    normalizedCode,
                    units
            );

            return result instanceof Boolean success && success;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Object tryGetterOrField(
            Plugin plugin,
            String getterName,
            String fieldName
    ) {
        try {
            Method getter = plugin.getClass().getMethod(getterName);
            return getter.invoke(plugin);
        } catch (Throwable ignored) {
            // Fall through to field lookup.
        }

        try {
            Field field = plugin.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.get(plugin);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
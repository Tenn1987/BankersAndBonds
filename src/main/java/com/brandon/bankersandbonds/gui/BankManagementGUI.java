package com.brandon.bankersandbonds.gui;

import com.brandon.bankersandbonds.bank.BenchBankStorage;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class BankManagementGUI {

    public static final String TITLE = "Bank Management";

    public static final int SLOT_RENAME = 11;
    public static final int SLOT_APR    = 13;
    public static final int SLOT_ALERTS = 15;
    public static final int SLOT_SPREAD = 17;
    public static final int SLOT_BACK   = 22;

    public static final String ACT_RENAME = "mgmt_rename";
    public static final String ACT_APR = "mgmt_apr";
    public static final String ACT_ALERTS = "mgmt_alerts";
    public static final String ACT_SPREAD = "mgmt_spread";
    public static final String ACT_BACK = "mgmt_back";

    private BankManagementGUI() {}

    public static void open(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, Component.text(TITLE));
        p.openInventory(inv);
    }

    public static void render(JavaPlugin plugin,
                              Inventory inv,
                              BenchBankStorage.BankMeta meta,
                              long totalDeposits,
                              boolean isPresident) {

        inv.clear();

        if (meta == null) {
            inv.setItem(13, item(Material.BARRIER, "Error", List.of(
                    "Missing bank meta.",
                    "Re-open the bench."
            )));
            return;
        }

        long nativeReserves = meta.reserve(meta.currency);
        double ratio = (totalDeposits <= 0) ? 1.0 : ((double) nativeReserves / (double) totalDeposits);

        // Rename
        inv.setItem(SLOT_RENAME, button(plugin, Material.NAME_TAG, "Rename Bank", List.of(
                "Current: " + meta.name,
                "Click to set name (anvil input)"
        ), ACT_RENAME));

        // APR control
        inv.setItem(SLOT_APR, button(plugin, Material.CLOCK, "Deposit APR", List.of(
                "Current: " + String.format(Locale.US, "%.1f%%", meta.depositApr * 100.0),
                "Left-click: +0.5%",
                "Right-click: -0.5%"
        ), ACT_APR));

        // Alert thresholds
        inv.setItem(SLOT_ALERTS, button(plugin, Material.REDSTONE, "Reserve Alerts", List.of(
                "Low amount: " + meta.lowReserveAmount,
                "Low ratio: " + String.format(Locale.US, "%.2f", meta.lowReserveRatio),
                "Left-click: +50 amount",
                "Right-click: -50 amount",
                "Shift-left: +0.05 ratio",
                "Shift-right: -0.05 ratio",
                " ",
                "Native reserves: " + nativeReserves + " " + meta.currency,
                "FX currencies held: " + meta.reserves.size(),
                "Deposits total: " + totalDeposits + " " + meta.currency,
                "Reserve ratio: " + String.format(Locale.US, "%.2f", ratio)
        ), ACT_ALERTS));


        // Exchange spread control
        inv.setItem(SLOT_SPREAD, button(plugin, Material.EMERALD, "Exchange Spread", List.of(
                "Current: " + String.format(Locale.US, "%.1f%%", meta.spreadPct * 100.0),
                "Left-click: +1.0%",
                "Right-click: -1.0%",
                "Range: 0% to 50%"
        ), ACT_SPREAD));

        // Back
        inv.setItem(SLOT_BACK, button(plugin, Material.ARROW, "Back", List.of(
                "Return to bench"
        ), ACT_BACK));

        if (!isPresident) {
            inv.setItem(4, item(Material.BARRIER, "Not President", List.of(
                    "You do not have access."
            )));
        }
    }

    public static String actionOf(JavaPlugin plugin, ItemStack stack) {
        if (stack == null) return null;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return null;
        NamespacedKey key = new NamespacedKey(plugin, "bab_action");
        return meta.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private static ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack it = new ItemStack(mat);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("§e" + name));
            if (lore != null && !lore.isEmpty()) {
                List<Component> cl = new ArrayList<>();
                for (String s : lore) cl.add(Component.text("§7" + s));
                meta.lore(cl);
            }
            it.setItemMeta(meta);
        }
        return it;
    }

    private static ItemStack button(JavaPlugin plugin, Material mat, String name, List<String> lore, String action) {
        ItemStack it = item(mat, name, lore);
        tagAction(plugin, it, action);
        return it;
    }

    private static void tagAction(JavaPlugin plugin, ItemStack it, String action) {
        if (it == null) return;
        ItemMeta meta = it.getItemMeta();
        if (meta == null) return;
        NamespacedKey key = new NamespacedKey(plugin, "bab_action");
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, action);
        it.setItemMeta(meta);
    }

    public static String getManageBenchId(JavaPlugin plugin, Player p) {
        NamespacedKey key = new NamespacedKey(plugin, "manage_bench_id");
        return p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    public static void setManageBenchId(JavaPlugin plugin, Player p, String benchId) {
        NamespacedKey key = new NamespacedKey(plugin, "manage_bench_id");
        if (benchId == null || benchId.isBlank()) {
            p.getPersistentDataContainer().remove(key);
        } else {
            p.getPersistentDataContainer().set(key, PersistentDataType.STRING, benchId);
        }
    }

}
package com.brandon.bankersandbonds.gui;

import com.brandon.bankersandbonds.bab.BabHook;
import com.brandon.bankersandbonds.mpc.MpcHook;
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
import java.util.Optional;

public final class BankerGUI {

    public static final String TITLE = "Moneychanger Bench";

    // Layout slots (visual only; logic uses PDC action tags)
    public static final int SLOT_FROM     = 10;
    public static final int SLOT_TO       = 12;
    public static final int SLOT_AMOUNT   = 14;
    public static final int SLOT_QUOTE    = 16;
    public static final int SLOT_EXCHANGE = 22;
    public static final int SLOT_CLOSE    = 26;

    // Action keys
    public static final String ACT_FROM = "from";
    public static final String ACT_TO = "to";
    public static final String ACT_AMOUNT = "amount";
    public static final String ACT_EXCHANGE = "exchange";
    public static final String ACT_CLOSE = "close";

    private BankerGUI() {}

    public static void open(Player player) {
        Inventory inv = Bukkit.createInventory(null, 27, TITLE);
        player.openInventory(inv);
    }

    public static void render(JavaPlugin plugin,
                              Inventory inv,
                              Player player,
                              BankerSession session,
                              BabHook babHook,
                              MpcHook mpcHook,
                              double spreadPct,
                              boolean requireBurg) {

        inv.clear();

        inv.setItem(SLOT_FROM, button(plugin, Material.PAPER, "From",
                List.of("§7" + session.fromCode, "§8Click to cycle"),
                ACT_FROM));

        inv.setItem(SLOT_TO, button(plugin, Material.MAP, "To",
                List.of("§7" + session.toCode, "§8Click to cycle"),
                ACT_TO));

        inv.setItem(SLOT_AMOUNT, button(plugin, Material.GOLD_NUGGET, "Amount",
                List.of("§7" + session.amount, "§8Click to change"),
                ACT_AMOUNT));

        // Quote
        List<String> lore = new ArrayList<>();

        if (!mpcHook.isAvailable()) {
            lore.add("§cMPC not available.");
            lore.add("§7Install/enable MultiPolarCurrency.");
            inv.setItem(SLOT_QUOTE, item(Material.BOOK, "Quote", lore));
        } else {
            Optional<BabHook.BurgInfo> bi = (babHook.isAvailable())
                    ? babHook.burgInfoAt(player.getLocation())
                    : Optional.empty();

            double mcfee = bi.map(BabHook.BurgInfo::mcfeePct).orElse(0.0);

            if (requireBurg && bi.isEmpty()) {
                lore.add("§cMust be inside a burg.");
                lore.add("§7(Official benches only)");
                inv.setItem(SLOT_QUOTE, item(Material.BOOK, "Quote", lore));
            } else {
                double fromRate = mpcHook.rate(session.fromCode);
                double toRate = mpcHook.rate(session.toCode);

                if (fromRate <= 0 || toRate <= 0) {
                    lore.add("§cRate unavailable.");
                    inv.setItem(SLOT_QUOTE, item(Material.BOOK, "Quote", lore));
                } else {
                    double grossTo = (session.amount * fromRate) / toRate;
                    double afterSpread = grossTo * (1.0 - spreadPct);

                    long feeTo = (long) Math.floor(afterSpread * mcfee);
                    long payout = (long) Math.floor(afterSpread - feeTo);

                    lore.add("§7" + session.amount + " " + session.fromCode + " §8→ §f" + payout + " " + session.toCode);
                    lore.add("§7Spread: §f" + pct(spreadPct));
                    lore.add("§7Civic mcfee: §f" + pct(mcfee));
                    if (feeTo > 0 && mcfee > 0) lore.add("§7Tax: §f" + feeTo + " " + session.toCode);

                    inv.setItem(SLOT_QUOTE, item(Material.BOOK, "Quote", lore));
                }
            }
        }

        inv.setItem(SLOT_EXCHANGE, button(plugin, Material.LIME_WOOL, "Exchange",
                List.of("§7Click to execute"),
                ACT_EXCHANGE));

        inv.setItem(SLOT_CLOSE, button(plugin, Material.BARRIER, "Close",
                List.of("§7Click to close"),
                ACT_CLOSE));
    }

    public static String actionOf(JavaPlugin plugin, ItemStack stack) {
        if (stack == null) return null;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return null;
        NamespacedKey key = new NamespacedKey(plugin, "bab_action");
        return meta.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private static String pct(double r) {
        return String.format("%.1f%%", r * 100.0);
    }

    private static ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack it = new ItemStack(mat);
        ItemMeta meta = it.getItemMeta();
        meta.setDisplayName("§e" + name);
        meta.setLore(lore);
        it.setItemMeta(meta);
        return it;
    }

    private static ItemStack button(JavaPlugin plugin, Material mat, String name, List<String> lore, String action) {
        ItemStack it = item(mat, name, lore);
        ItemMeta meta = it.getItemMeta();
        NamespacedKey key = new NamespacedKey(plugin, "bab_action");
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, action);
        it.setItemMeta(meta);
        return it;
    }
}

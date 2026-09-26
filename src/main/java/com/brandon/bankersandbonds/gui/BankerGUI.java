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

public final class BankerGUI {

    public static final String TITLE = "Moneychanger Bench";

    public static final int SLOT_TAB_EXCHANGE = 0;
    public static final int SLOT_TAB_BANK = 8;

    public static final int SLOT_AMOUNT = 14;
    public static final int SLOT_QUOTE = 16;
    public static final int SLOT_CLOSE = 26;

    public static final int SLOT_FROM = 10;
    public static final int SLOT_TO = 12;
    public static final int SLOT_EXCHANGE = 22;

    public static final int SLOT_BANK_CURRENCY = 10;
    public static final String ACT_BANK_CURRENCY = "bank_currency";
    public static final int SLOT_DEPOSIT = 20;
    public static final int SLOT_WITHDRAW = 24;
    public static final int SLOT_PRES = 22;

    public static final String ACT_TAB_EXCHANGE = "tab_exchange";
    public static final String ACT_TAB_BANK = "tab_bank";

    public static final String ACT_FROM = "from";
    public static final String ACT_TO = "to";
    public static final String ACT_AMOUNT = "amount";
    public static final String ACT_EXCHANGE = "exchange";

    public static final String ACT_DEPOSIT = "deposit";
    public static final String ACT_WITHDRAW = "withdraw";

    public static final String ACT_CLOSE = "close";

    private BankerGUI() {
    }

    public static void open(Player player) {
        Inventory inv = Bukkit.createInventory(null, 27, Component.text(TITLE));
        player.openInventory(inv);
    }

    public static void render(JavaPlugin plugin,
                              Inventory inv,
                              Player player,
                              BankerSession session,
                              boolean mpcAvailable,
                              String exchangeQuoteLine,
                              List<String> exchangeLore,
                              BenchBankStorage.BankMeta bankMeta,
                              long bankBalance,
                              long totalDeposits,
                              boolean isPresident) {

        inv.clear();

        inv.setItem(SLOT_TAB_EXCHANGE,
                button(plugin,
                        (session.mode == BankerSession.Mode.EXCHANGE ? Material.LIME_DYE : Material.GRAY_DYE),
                        "Exchange",
                        List.of("Money changing"),
                        ACT_TAB_EXCHANGE));

        inv.setItem(SLOT_TAB_BANK,
                button(plugin,
                        (session.mode == BankerSession.Mode.BANK ? Material.LIME_DYE : Material.GRAY_DYE),
                        "Bank",
                        List.of("Deposit / Withdraw"),
                        ACT_TAB_BANK));

        inv.setItem(SLOT_AMOUNT, button(plugin, Material.GOLD_NUGGET, "Amount",
                List.of(String.valueOf(session.amount), "Click to change"),
                ACT_AMOUNT));

        if (session.mode == BankerSession.Mode.EXCHANGE) {
            inv.setItem(SLOT_FROM, button(plugin, Material.PAPER, "From",
                    List.of(session.fromCode, "Click to cycle"),
                    ACT_FROM));

            inv.setItem(SLOT_TO, button(plugin, Material.MAP, "To",
                    List.of(session.toCode, "Click to cycle"),
                    ACT_TO));

            if (!mpcAvailable) {
                inv.setItem(SLOT_QUOTE, item(Material.BOOK, "Quote",
                        List.of("MPC not available.", "Install/enable MultiPolarCurrency.")));
            } else {
                List<String> lore = new ArrayList<>();
                if (exchangeQuoteLine != null) lore.add(exchangeQuoteLine);
                if (exchangeLore != null) lore.addAll(exchangeLore);
                inv.setItem(SLOT_QUOTE, item(Material.BOOK, "Quote", lore));
            }

            inv.setItem(SLOT_EXCHANGE, button(plugin, Material.LIME_WOOL, "Exchange",
                    List.of("Click to execute"),
                    ACT_EXCHANGE));

        } else {
            String selected = session.bankCode == null && bankMeta != null
                    ? bankMeta.currency : session.bankCode;
            inv.setItem(SLOT_BANK_CURRENCY, button(plugin, Material.PAPER, "Bank Currency",
                    List.of(selected == null ? "Unavailable" : selected, "Click to cycle currencies"),
                    ACT_BANK_CURRENCY));
            if (bankMeta == null) {
                inv.setItem(SLOT_QUOTE, item(Material.BOOK, "Bank",
                        List.of("No bank meta (bench not bound).", "Re-open the bench.")));
            } else {
                long nativeReserves = bankMeta.reserve(selected);
                double ratio = (totalDeposits <= 0) ? 1.0 : ((double) nativeReserves / (double) totalDeposits);
                inv.setItem(SLOT_QUOTE, item(Material.BOOK, "Bank Status",
                        List.of(
                                bankMeta.name,
                                "Account currency: " + selected,
                                "Your balance: " + bankBalance + " " + selected,
                                "Reserves: " + nativeReserves + " " + selected,
                                "FX currencies held: " + bankMeta.reserves.size(),
                                "Reserve ratio: " + String.format(Locale.US, "%.2f", ratio),
                                "Deposit APR: " + String.format(Locale.US, "%.1f%%", bankMeta.depositApr * 100.0),
                                "Exchange spread: " + String.format(Locale.US, "%.1f%%", bankMeta.spreadPct * 100.0)
                        )));
            }

            inv.setItem(SLOT_DEPOSIT, button(plugin, Material.CHEST, "Deposit",
                    List.of("Consumes " + selected + " coins", "Credits " + selected + " account"),
                    ACT_DEPOSIT));

            inv.setItem(SLOT_WITHDRAW, button(plugin, Material.DISPENSER, "Withdraw",
                    List.of("Pays " + selected + " coins", "Only if reserves allow"),
                    ACT_WITHDRAW));

            if (isPresident && bankMeta != null) {
                ItemStack pres = item(Material.GOLDEN_HELMET, "President Panel",
                        List.of(
                                "Left-click: +0.5% APR",
                                "Right-click: -0.5% APR",
                                "Low amt: " + bankMeta.lowReserveAmount,
                                "Low ratio: " + String.format(Locale.US, "%.2f", bankMeta.lowReserveRatio)
                        ));
                tagAction(plugin, pres, "pres_panel");
                inv.setItem(SLOT_PRES, pres);
            }
        }

        inv.setItem(SLOT_CLOSE, button(plugin, Material.BARRIER, "Close",
                List.of("Click to close"),
                ACT_CLOSE));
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
}
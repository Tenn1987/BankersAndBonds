package com.brandon.bankersandbonds.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class BankNameAnvilUI {

    public static final String TITLE = "Set Bank Name";

    private BankNameAnvilUI() {}

    public static void open(Player p, String currentName) {
        Inventory inv = Bukkit.createInventory(null, InventoryType.ANVIL, Component.text(TITLE));

        ItemStack paper = new ItemStack(Material.PAPER);
        ItemMeta meta = paper.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(currentName == null ? "Local Bank" : currentName));
            paper.setItemMeta(meta);
        }
        inv.setItem(0, paper);
        p.openInventory(inv);
    }

    public static String getProposedName(AnvilInventory inv) {
        ItemStack result = inv.getItem(2);
        if (result == null || !result.hasItemMeta()) return null;
        Component dn = result.getItemMeta().displayName();
        if (dn == null) return null;
        return PlainTextComponentSerializer.plainText().serialize(dn);
    }
}

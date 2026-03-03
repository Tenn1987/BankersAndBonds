package com.brandon.bankersandbonds.gui;

import com.brandon.bankersandbonds.bank.BenchBankService;
import com.brandon.bankersandbonds.bank.BenchBankStorage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;

public final class BankManagementGUIListener implements Listener {

    private final JavaPlugin plugin;
    private final BankerSessionManager sessions;
    private final BenchBankService bank;

    public BankManagementGUIListener(JavaPlugin plugin, BankerSessionManager sessions, BenchBankService bank) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.bank = bank;
    }

    private static boolean isMgmtGui(InventoryView view) {
        if (view == null) return false;
        String plain = PlainTextComponentSerializer.plainText().serialize(view.title());
        return BankManagementGUI.TITLE.equals(plain);
    }

    private static boolean isNameGui(InventoryView view) {
        if (view == null) return false;
        String plain = PlainTextComponentSerializer.plainText().serialize(view.title());
        return BankNameAnvilUI.TITLE.equals(plain);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (isMgmtGui(e.getView()) || isNameGui(e.getView())) e.setCancelled(true);
    }

    @EventHandler
    public void onMgmtOpen(InventoryOpenEvent e) {
        if (!isMgmtGui(e.getView())) return;
        if (!(e.getPlayer() instanceof Player p)) return;

        BankerSession s = sessions.getOrCreate(p.getUniqueId(), "SHEKEL", "JDN");

        // ✅ FIX: session may be empty because BankerGUI closes & clears session when switching
        sessions.hydrateBenchFromPlayer(p, s);

        if (s.benchId == null || s.benchId.isBlank()) {
            p.sendMessage("§cBench context missing. Re-open the bench.");
            p.closeInventory();
            return;
        }

        BenchBankStorage.BankMeta meta = bank.meta(s.benchId, s.benchOwnerUuid, "SHEKEL", "Local Bank");

        // ✅ Repair banks created during the “null president” period (optional but helpful)
        if (meta != null && meta.president == null && s.benchOwnerUuid != null) {
            meta.president = s.benchOwnerUuid;
            bank.save();
        }

        boolean pres = bank.isPresident(meta, p.getUniqueId());
        long total = bank.totalDeposits(s.benchId);

        BankManagementGUI.render(plugin, e.getView().getTopInventory(), meta, total, pres);
    }

    @EventHandler
    public void onMgmtClick(InventoryClickEvent e) {
        if (!isMgmtGui(e.getView())) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;

        if (e.getClickedInventory() == null ||
                !e.getClickedInventory().equals(e.getView().getTopInventory())) return;

        e.setCancelled(true);

        BankerSession s = sessions.getOrCreate(p.getUniqueId(), "SHEKEL", "JDN");

        // ✅ FIX: hydrate bench context every time
        sessions.hydrateBenchFromPlayer(p, s);

        if (s.benchId == null || s.benchId.isBlank()) {
            p.sendMessage("§cBench context missing. Re-open the bench.");
            p.closeInventory();
            return;
        }

        BenchBankStorage.BankMeta meta = bank.meta(s.benchId, s.benchOwnerUuid, "SHEKEL", "Local Bank");
        if (meta != null && meta.president == null && s.benchOwnerUuid != null) {
            meta.president = s.benchOwnerUuid;
            bank.save();
        }

        if (!bank.isPresident(meta, p.getUniqueId())) {
            p.sendMessage("§cYou are not the bank president.");
            p.closeInventory();
            return;
        }

        String action = BankManagementGUI.actionOf(plugin, e.getCurrentItem());
        if (action == null) return;

        switch (action) {
            case BankManagementGUI.ACT_BACK -> {
                BankerGUI.open(p);
                return;
            }
            case BankManagementGUI.ACT_RENAME -> {
                BankNameAnvilUI.open(p, meta.name);
                return;
            }
            case BankManagementGUI.ACT_APR -> {
                if (e.isLeftClick()) bank.adjustDepositApr(p, meta, 0.005);
                if (e.isRightClick()) bank.adjustDepositApr(p, meta, -0.005);
            }
            case BankManagementGUI.ACT_ALERTS -> {
                if (e.isShiftClick() && e.isLeftClick()) {
                    meta.lowReserveRatio = clamp(meta.lowReserveRatio + 0.05, 0.0, 1.0);
                    p.sendMessage("§6Low reserve ratio: §f" + fmt(meta.lowReserveRatio));
                } else if (e.isShiftClick() && e.isRightClick()) {
                    meta.lowReserveRatio = clamp(meta.lowReserveRatio - 0.05, 0.0, 1.0);
                    p.sendMessage("§6Low reserve ratio: §f" + fmt(meta.lowReserveRatio));
                } else if (e.isLeftClick()) {
                    meta.lowReserveAmount = Math.max(0, meta.lowReserveAmount + 50);
                    p.sendMessage("§6Low reserve amount: §f" + meta.lowReserveAmount);
                } else if (e.isRightClick()) {
                    meta.lowReserveAmount = Math.max(0, meta.lowReserveAmount - 50);
                    p.sendMessage("§6Low reserve amount: §f" + meta.lowReserveAmount);
                }
                bank.save();
            }
        }

        long total = bank.totalDeposits(s.benchId);
        BankManagementGUI.render(plugin, e.getView().getTopInventory(), meta, total, true);
    }

    @EventHandler
    public void onNameGuiClick(InventoryClickEvent e) {
        if (!isNameGui(e.getView())) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;

        if (!(e.getInventory() instanceof AnvilInventory anvil)) return;

        // Only allow result slot
        if (e.getRawSlot() != 2) {
            e.setCancelled(true);
            return;
        }
        e.setCancelled(true);

        BankerSession s = sessions.getOrCreate(p.getUniqueId(), "SHEKEL", "JDN");

        // ✅ FIX: hydrate bench context here too
        sessions.hydrateBenchFromPlayer(p, s);

        if (s.benchId == null || s.benchId.isBlank()) {
            p.sendMessage("§cBench context missing. Re-open the bench.");
            p.closeInventory();
            return;
        }

        BenchBankStorage.BankMeta meta = bank.meta(s.benchId, s.benchOwnerUuid, "SHEKEL", "Local Bank");
        if (meta != null && meta.president == null && s.benchOwnerUuid != null) {
            meta.president = s.benchOwnerUuid;
            bank.save();
        }

        if (!bank.isPresident(meta, p.getUniqueId())) {
            p.sendMessage("§cYou are not the bank president.");
            p.closeInventory();
            return;
        }

        String proposed = BankNameAnvilUI.getProposedName(anvil);
        if (proposed == null) proposed = "Local Bank";
        proposed = proposed.trim();

        if (proposed.isBlank()) {
            p.sendMessage("§cName cannot be blank.");
            return;
        }
        if (proposed.length() > 24) {
            p.sendMessage("§cName too long (max 24 chars).");
            return;
        }

        meta.name = proposed;
        bank.save();

        p.sendMessage("§aBank renamed to §f" + proposed + "§a.");
        BankManagementGUI.open(p);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static String fmt(double v) {
        return String.format(Locale.US, "%.2f", v);
    }
}

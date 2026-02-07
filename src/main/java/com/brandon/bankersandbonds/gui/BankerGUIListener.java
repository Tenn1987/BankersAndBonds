package com.brandon.bankersandbonds.gui;

import com.brandon.bankersandbonds.bab.BabHook;
import com.brandon.bankersandbonds.mpc.MpcHook;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class BankerGUIListener implements Listener {

    private final JavaPlugin plugin;
    private final BankerSessionManager sessions;
    private final BabHook babHook;
    private final MpcHook mpcHook;

    // v0.1.0 knobs
    private final double spreadPct = 0.10;    // banker spread
    private final boolean requireBurg = true; // official benches only

    // amount steps
    private static final long[] AMOUNTS = new long[]{1, 5, 10, 25, 50, 64};

    public BankerGUIListener(JavaPlugin plugin,
                             BankerSessionManager sessions,
                             BabHook babHook,
                             MpcHook mpcHook) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.babHook = babHook;
        this.mpcHook = mpcHook;
    }

    private static boolean isBankerGui(InventoryView view) {
        return view != null && BankerGUI.TITLE.equals(view.getTitle());
    }

    @EventHandler
    public void onOpen(InventoryOpenEvent e) {
        if (!isBankerGui(e.getView())) return;
        if (!(e.getPlayer() instanceof Player p)) return;

        BankerSession s = sessions.getOrCreate(p.getUniqueId(), defaultFrom(), defaultTo());
        BankerGUI.render(plugin, e.getView().getTopInventory(), p, s, babHook, mpcHook, spreadPct, requireBurg);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (!isBankerGui(e.getView())) return;
        e.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!isBankerGui(e.getView())) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;

        // Block interaction with the top inventory only
        if (e.getClickedInventory() == null ||
                !e.getClickedInventory().equals(e.getView().getTopInventory())) {
            return;
        }

        e.setCancelled(true);

        String action = BankerGUI.actionOf(plugin, e.getCurrentItem());
        if (action == null) return;

        BankerSession s = sessions.getOrCreate(p.getUniqueId(), defaultFrom(), defaultTo());

        switch (action) {
            case BankerGUI.ACT_CLOSE -> {
                p.closeInventory();
                return;
            }
            case BankerGUI.ACT_FROM -> s.fromCode = cycleCurrency(s.fromCode);
            case BankerGUI.ACT_TO -> s.toCode = cycleCurrency(s.toCode);
            case BankerGUI.ACT_AMOUNT -> s.amount = cycleAmount(s.amount);
            case BankerGUI.ACT_EXCHANGE -> execute(p, s);
            default -> { return; }
        }

        BankerGUI.render(plugin, e.getView().getTopInventory(), p, s, babHook, mpcHook, spreadPct, requireBurg);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!isBankerGui(e.getView())) return;
        sessions.clear(e.getPlayer().getUniqueId());
    }

    private String defaultFrom() {
        List<String> codes = mpcHook.listEnabledCurrencyCodes();
        return codes.isEmpty() ? "SHEKEL" : codes.get(0);
    }

    private String defaultTo() {
        List<String> codes = mpcHook.listEnabledCurrencyCodes();
        return codes.size() >= 2 ? codes.get(1) : (codes.isEmpty() ? "JDN" : codes.get(0));
    }

    private String cycleCurrency(String current) {
        List<String> list = new ArrayList<>(mpcHook.listEnabledCurrencyCodes());
        if (list.isEmpty()) return current;

        int idx = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).equalsIgnoreCase(current)) { idx = i; break; }
        }
        return list.get((idx + 1) % list.size());
    }

    private long cycleAmount(long current) {
        for (int i = 0; i < AMOUNTS.length; i++) {
            if (AMOUNTS[i] == current) return AMOUNTS[(i + 1) % AMOUNTS.length];
        }
        return AMOUNTS[0];
    }

    private void execute(Player p, BankerSession s) {
        if (!mpcHook.isAvailable()) {
            p.sendMessage("§cMultiPolarCurrency is not available.");
            return;
        }

        Optional<BabHook.BurgInfo> burgInfoOpt = babHook.isAvailable()
                ? babHook.burgInfoAt(p.getLocation())
                : Optional.empty();

        if (requireBurg && burgInfoOpt.isEmpty()) {
            p.sendMessage("§cYou must be inside a burg to use the banker.");
            return;
        }

        double mcfee = burgInfoOpt.map(BabHook.BurgInfo::mcfeePct).orElse(0.0);
        UUID treasuryId = burgInfoOpt.map(BabHook.BurgInfo::treasuryId).orElse(null);

        double fromRate = mpcHook.rate(s.fromCode);
        double toRate = mpcHook.rate(s.toCode);
        if (fromRate <= 0 || toRate <= 0) {
            p.sendMessage("§cRates unavailable right now.");
            return;
        }

        // Convert: FROM -> reference -> TO
        double grossTo = (s.amount * fromRate) / toRate;

        // Banker spread
        double afterSpread = grossTo * (1.0 - spreadPct);

        // Civic fee (mcfee) charged in TO units
        long feeTo = (long) Math.floor(afterSpread * mcfee);

        // Player payout in TO units
        long payout = (long) Math.floor(afterSpread - feeTo);

        if (payout <= 0) {
            p.sendMessage("§cThat exchange would pay 0. Increase amount.");
            return;
        }

        // Take physical FROM
        long removed = mpcHook.removePhysical(p, s.fromCode, s.amount);
        if (removed < s.amount) {
            if (removed > 0) mpcHook.givePhysical(p, s.fromCode, removed);
            p.sendMessage("§cYou don't have enough " + s.fromCode + " coins.");
            return;
        }

        // Pay physical TO
        boolean paid = mpcHook.givePhysical(p, s.toCode, payout);
        if (!paid) {
            // rollback
            mpcHook.givePhysical(p, s.fromCode, s.amount);
            p.sendMessage("§cCould not pay out " + s.toCode + " (currency missing?).");
            return;
        }

        // Deposit civic fee to burg treasury (already converted into TO currency)
        if (feeTo > 0 && treasuryId != null) {
            boolean ok = mpcHook.depositWallet(treasuryId, s.toCode, feeTo);
            if (!ok) {
                // Do not let taxes vanish; refund as extra payout
                mpcHook.givePhysical(p, s.toCode, feeTo);
                p.sendMessage("§eWarning: treasury deposit failed; refunded civic fee to you.");
            }
        }

        p.sendMessage("§aExchanged §f" + s.amount + " " + s.fromCode +
                " §afor §f" + payout + " " + s.toCode + "§a.");
        if (feeTo > 0 && mcfee > 0) {
            p.sendMessage("§7Civic mcfee paid: §f" + feeTo + " " + s.toCode + "§7.");
        }
    }
}
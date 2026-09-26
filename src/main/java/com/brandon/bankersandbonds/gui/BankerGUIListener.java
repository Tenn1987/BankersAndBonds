package com.brandon.bankersandbonds.gui;

import com.brandon.bankersandbonds.bab.BabHook;
import com.brandon.bankersandbonds.bank.BenchBankService;
import com.brandon.bankersandbonds.bank.BenchBankStorage;
import com.brandon.bankersandbonds.mpc.MpcHook;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class BankerGUIListener implements Listener {

    private final JavaPlugin plugin;
    private final BankerSessionManager sessions;
    private final BabHook babHook;
    private final MpcHook mpcHook;
    private final BenchBankService bank;

    // player PDC fallbacks for robust context
    private final NamespacedKey manageBenchIdKey;

    // v0.1.0 knobs (exchange)
    private final boolean requireBurg = true;    // official benches only
    private final double pressureDivisor = 10000.0; // reference-value trade pressure scale

    // amount steps
    private static final long[] AMOUNTS = new long[]{1, 5, 10, 25, 50, 64, 100, 250};

    public BankerGUIListener(JavaPlugin plugin,
                             BankerSessionManager sessions,
                             BabHook babHook,
                             MpcHook mpcHook,
                             BenchBankService bank) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.babHook = babHook;
        this.mpcHook = mpcHook;
        this.bank = bank;

        this.manageBenchIdKey = new NamespacedKey(plugin, "manage_bench_id");
    }

    private static boolean isBankerGui(InventoryView view) {
        if (view == null) return false;
        String plain = PlainTextComponentSerializer.plainText().serialize(view.title());
        return plain != null && plain.contains("Moneychanger Bench");
    }

    /**
     * Render on open so the player never sees an empty top inventory.
     *
     * IMPORTANT: Hydrate bench context BEFORE rendering, otherwise we can render
     * against a null/stale owner UUID which makes the bank appear "empty" and
     * blocks the president panel.
     */
    @EventHandler
    public void onOpen(InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        if (!isBankerGui(e.getView())) return;

        BankerSession s = sessions.getOrCreate(p.getUniqueId(), defaultFrom(), defaultTo());
        sessions.hydrateBenchFromPlayer(p, s);
        render(e.getView(), p, s);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!isBankerGui(e.getView())) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;

        if (e.getClickedInventory() == null ||
                !e.getClickedInventory().equals(e.getView().getTopInventory())) {
            return;
        }

        e.setCancelled(true);

        String action = BankerGUI.actionOf(plugin, e.getCurrentItem());
        if (action == null) return;

        BankerSession s = sessions.getOrCreate(p.getUniqueId(), defaultFrom(), defaultTo());
        sessions.hydrateBenchFromPlayer(p, s);

        switch (action) {
            case BankerGUI.ACT_CLOSE -> {
                p.closeInventory();
                return;
            }
            case BankerGUI.ACT_TAB_EXCHANGE -> s.mode = BankerSession.Mode.EXCHANGE;
            case BankerGUI.ACT_TAB_BANK -> {
                s.mode = BankerSession.Mode.BANK;
                sessions.hydrateBenchFromPlayer(p, s);
            }

            case BankerGUI.ACT_FROM -> s.fromCode = cycleCurrency(s.fromCode);
            case BankerGUI.ACT_TO -> s.toCode = cycleCurrency(s.toCode);
            case BankerGUI.ACT_AMOUNT -> s.amount = cycleAmount(s.amount);
            case BankerGUI.ACT_BANK_CURRENCY -> {
                if (s.mode == BankerSession.Mode.BANK && requireBenchId(p, s) != null)
                    s.bankCode = cycleCurrency(s.bankCode == null ? bank.meta(
                            s.benchId, s.benchOwnerUuid, defaultFrom(), "Local Bank").currency : s.bankCode);
            }

            case BankerGUI.ACT_EXCHANGE -> executeExchange(p, s);

            case BankerGUI.ACT_DEPOSIT -> {
                String benchId = requireBenchId(p, s);
                if (benchId == null) return;
                executeDeposit(p, s);
            }
            case BankerGUI.ACT_WITHDRAW -> {
                String benchId = requireBenchId(p, s);
                if (benchId == null) return;
                executeWithdraw(p, s);
            }

            default -> {
                // President slot (opens management GUI)
                if (s.mode == BankerSession.Mode.BANK && e.getRawSlot() == BankerGUI.SLOT_PRES) {
                    String benchId = requireBenchId(p, s);
                    if (benchId == null) return;
                    handlePresidentClick(p, s);
                }
            }
        }

        sessions.hydrateBenchFromPlayer(p, s);
        render(e.getView(), p, s);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!isBankerGui(e.getView())) return;
        sessions.clear(e.getPlayer().getUniqueId());
        bank.save();
    }

    private void render(InventoryView view, Player p, BankerSession s) {
        // Ensure bench context is present for the bank tab before we compute meta/president.
        if (s.mode == BankerSession.Mode.BANK) {
            sessions.hydrateBenchFromPlayer(p, s);
        }

        // Resolve the physical bench bank for both tabs.
        BenchBankStorage.BankMeta meta = null;
        long bal = 0;
        long total = 0;
        boolean pres = false;

        if (s.benchId != null && !s.benchId.isBlank()) {
            String currencyDefault = mpcHook.isAvailable() ? s.fromCode : "SHEKEL";
            meta = bank.meta(s.benchId, s.benchOwnerUuid, currencyDefault, "Local Bank");
            if (s.bankCode == null) s.bankCode = meta.currency;
            bal = bank.balance(s.benchId, p.getUniqueId(), s.bankCode);
            total = bank.totalDeposits(s.benchId, s.bankCode);
            pres = bank.isPresident(meta, p.getUniqueId());
        }

        double bankSpread = meta == null ? 0.10 : meta.spreadPct;

        // Exchange quote precompute
        String quoteLine = null;
        List<String> quoteLore = new ArrayList<>();

        if (mpcHook.isAvailable()) {
            Optional<BabHook.BurgInfo> bi = (babHook.isAvailable())
                    ? babHook.burgInfoAt(p.getLocation())
                    : Optional.empty();

            double mcfee = bi.map(BabHook.BurgInfo::mcfeePct).orElse(0.0);

            if (requireBurg && bi.isEmpty()) {
                quoteLore.add("§cMust be inside a burg.");
                quoteLore.add("§7(Official benches only)");
            } else {
                if (s.fromCode.equalsIgnoreCase(s.toCode)) {
                    quoteLore.add("§cChoose two different currencies.");
                } else {
                    double fromRate = mpcHook.rate(s.fromCode);
                    double toRate = mpcHook.rate(s.toCode);

                    if (fromRate <= 0 || toRate <= 0) {
                        quoteLore.add("§cRate unavailable.");
                    } else {
                        double grossTo = (s.amount * fromRate) / toRate;
                        double afterSpread = grossTo * (1.0 - bankSpread);

                        long feeTo = (long) Math.floor(afterSpread * mcfee);
                        long payout = (long) Math.floor(afterSpread - feeTo);

                        quoteLine = "§7" + s.amount + " " + s.fromCode
                                + " §8→ §f" + payout + " " + s.toCode;
                        quoteLore.add("§7Spread: §f" + pct(bankSpread));
                        quoteLore.add("§7Civic mcfee: §f" + pct(mcfee));

                        if (feeTo > 0 && mcfee > 0) {
                            quoteLore.add("§7Tax: §f" + feeTo + " " + s.toCode);
                        }
                    }
                }
            }
        }

        BankerGUI.render(plugin,
                view.getTopInventory(),
                p,
                s,
                mpcHook.isAvailable(),
                quoteLine,
                quoteLore,
                meta,
                bal,
                total,
                pres
        );
    }

    /**
     * Ensure we have a benchId + owner context for BANK actions.
     * Returns null if no context can be found.
     */
    private String requireBenchId(Player p, BankerSession s) {
        sessions.hydrateBenchFromPlayer(p, s);

        if (s.benchId != null && !s.benchId.isBlank() && s.benchOwnerUuid != null) {
            return s.benchId;
        }

        p.sendMessage("§cBench context missing. Re-open the bench.");
        return null;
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

    private void executeExchange(Player p, BankerSession s) {

        if (!mpcHook.isAvailable()) {
            p.sendMessage("§cMultiPolarCurrency not available.");
            return;
        }

        if (s.amount <= 0) {
            p.sendMessage("§cInvalid amount.");
            return;
        }

        if (s.fromCode.equalsIgnoreCase(s.toCode)) {
            p.sendMessage("§cYou cannot exchange a currency for itself.");
            return;
        }

        sessions.hydrateBenchFromPlayer(p, s);
        if (s.benchId == null || s.benchId.isBlank() || s.benchOwnerUuid == null) {
            p.sendMessage("§cBench context missing. Re-open the bench.");
            return;
        }

        BenchBankStorage.BankMeta meta = bank.meta(
                s.benchId,
                s.benchOwnerUuid,
                s.fromCode,
                "Local Bank"
        );
        double bankSpread = meta.spreadPct;

        // Burg requirement
        Optional<BabHook.BurgInfo> bi = babHook.isAvailable()
                ? babHook.burgInfoAt(p.getLocation())
                : Optional.empty();

        if (requireBurg && bi.isEmpty()) {
            p.sendMessage("§cYou must be inside a burg to exchange currency.");
            return;
        }

        double mcfee = bi.map(BabHook.BurgInfo::mcfeePct).orElse(0.0);

        double fromRate = mpcHook.rate(s.fromCode);
        double toRate = mpcHook.rate(s.toCode);

        if (fromRate <= 0 || toRate <= 0) {
            p.sendMessage("§cExchange rate unavailable.");
            return;
        }

        double grossTo = (s.amount * fromRate) / toRate;
        double afterSpread = grossTo * (1.0 - bankSpread);

        long feeTo = (long) Math.floor(afterSpread * mcfee);
        long payout = (long) Math.floor(afterSpread - feeTo);

        if (payout <= 0) {
            p.sendMessage("§cExchange would result in zero payout.");
            return;
        }

        long reserveRequired = payout + feeTo;
        long availableReserve = meta.reserve(s.toCode);
        if (availableReserve < reserveRequired) {
            p.sendMessage("§cThis bank has only §f" + availableReserve + " "
                    + s.toCode + "§c available; this trade requires §f"
                    + reserveRequired + " " + s.toCode + "§c.");
            return;
        }

        long removed = mpcHook.removePhysical(p, s.fromCode, s.amount);
        if (removed < s.amount) {
            if (removed > 0) {
                mpcHook.givePhysical(p, s.fromCode, removed);
            }

            p.sendMessage("§cYou don't have enough " + s.fromCode + ".");
            return;
        }

        if (!bank.removeReserve(s.benchId, s.toCode, reserveRequired)) {
            mpcHook.givePhysical(p, s.fromCode, s.amount);
            p.sendMessage("§cThe bank reserve changed before the trade completed.");
            return;
        }

        boolean paid = mpcHook.givePhysical(p, s.toCode, payout);
        if (!paid) {
            bank.addReserve(s.benchId, s.toCode, reserveRequired);
            mpcHook.givePhysical(p, s.fromCode, s.amount);
            p.sendMessage("§cFailed to create payout.");
            return;
        }

        long creditedFee = 0L;
        if (feeTo > 0 && mcfee > 0) {
            boolean ok = babHook.depositMcFee(
                    p.getLocation(),
                    s.toCode,
                    feeTo
            );

            if (ok) {
                creditedFee = feeTo;
            } else {
                bank.addReserve(s.benchId, s.toCode, feeTo);
                plugin.getLogger().warning("Failed to credit burg treasury; fee returned to bank reserve.");
            }
        }

        bank.addReserve(s.benchId, s.fromCode, s.amount);
        bank.save();

        /*
         * Record the trade's economic value.
         *
         * BankersAndBonds reports the value traded in reference units.
         * MultiPolarCurrency decides how that affects exchange rates.
         */
        double referenceTradeValue = s.amount * fromRate;

        boolean sellPressureRecorded = mpcHook.recordPressure(
                s.fromCode,
                -referenceTradeValue
        );

        boolean buyPressureRecorded = mpcHook.recordPressure(
                s.toCode,
                referenceTradeValue
        );

        if (!sellPressureRecorded || !buyPressureRecorded) {
            plugin.getLogger().warning(
                    "Exchange completed, but forex pressure was not fully recorded: "
                            + s.fromCode + " -> " + s.toCode
            );
        }

        p.sendMessage(
                "§aExchanged §f"
                        + s.amount
                        + " "
                        + s.fromCode
                        + " §a→ §f"
                        + payout
                        + " "
                        + s.toCode
                        + "§a at a §f"
                        + pct(bankSpread)
                        + "§a spread."
        );
    }

    private void executeDeposit(Player p, BankerSession s) {
        sessions.hydrateBenchFromPlayer(p, s);
        if (s.benchId == null || s.benchId.isBlank() || s.benchOwnerUuid == null) {
            p.sendMessage("§cBench context missing. Re-open the bench.");
            return;
        }

        BenchBankStorage.BankMeta meta = bank.meta(s.benchId, s.benchOwnerUuid, s.fromCode, "Local Bank");
        if (meta.president == null && s.benchOwnerUuid != null) meta.president = s.benchOwnerUuid;

        bank.deposit(p, s.benchId, meta, s.bankCode == null ? meta.currency : s.bankCode, s.amount);
    }

    private void executeWithdraw(Player p, BankerSession s) {
        sessions.hydrateBenchFromPlayer(p, s);
        if (s.benchId == null || s.benchId.isBlank() || s.benchOwnerUuid == null) {
            p.sendMessage("§cBench context missing. Re-open the bench.");
            return;
        }

        BenchBankStorage.BankMeta meta = bank.meta(s.benchId, s.benchOwnerUuid, s.fromCode, "Local Bank");
        if (meta.president == null && s.benchOwnerUuid != null) meta.president = s.benchOwnerUuid;

        bank.withdraw(p, s.benchId, meta, s.bankCode == null ? meta.currency : s.bankCode, s.amount);
    }

    private void handlePresidentClick(Player p, BankerSession s) {
        sessions.hydrateBenchFromPlayer(p, s);
        if (s.benchId == null || s.benchId.isBlank() || s.benchOwnerUuid == null) {
            p.sendMessage("§cBench context missing. Re-open the bench.");
            return;
        }

        BenchBankStorage.BankMeta meta =
                bank.meta(s.benchId, s.benchOwnerUuid, s.fromCode, "Local Bank");

        if (!bank.isPresident(meta, p.getUniqueId())) {
            p.sendMessage("§cYou are not the bank president.");
            return;
        }

        // Persist manage context for the management GUI
        p.getPersistentDataContainer().set(manageBenchIdKey, PersistentDataType.STRING, s.benchId);

        // Open management GUI (prefer overload with benchId if present)
        try {
            BankManagementGUI.class.getMethod("open", Player.class, String.class).invoke(null, p, s.benchId);
        } catch (Throwable ignored) {
            BankManagementGUI.setManageBenchId(plugin, p, s.benchId);
            BankManagementGUI.open(p);
        }
    }

    private static String pct(double r) {
        return String.format("%.1f%%", r * 100.0);
    }
}
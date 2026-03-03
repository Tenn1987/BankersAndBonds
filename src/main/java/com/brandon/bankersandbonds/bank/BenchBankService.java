package com.brandon.bankersandbonds.bank;

import com.brandon.bankersandbonds.mpc.MpcHook;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.LocalDate;
import java.util.*;

public final class BenchBankService {

    private final JavaPlugin plugin;
    private final MpcHook mpc;
    private final BenchBankStorage storage;
    private final BenchBankStorage.Data data;

    public BenchBankService(JavaPlugin plugin, MpcHook mpc) {
        this.plugin = plugin;
        this.mpc = mpc;
        this.storage = new BenchBankStorage(plugin);
        this.data = storage.load();
    }

    public void save() {
        storage.save(data);
    }

    public BenchBankStorage.BankMeta meta(String benchId, UUID presidentDefault, String currencyDefault, String nameDefault) {
        return data.meta.computeIfAbsent(benchId, k -> {
            BenchBankStorage.BankMeta m = new BenchBankStorage.BankMeta();
            m.president = presidentDefault;
            m.currency = (currencyDefault == null || currencyDefault.isBlank())
                    ? "SHEKEL"
                    : currencyDefault.toUpperCase(Locale.ROOT);
            m.name = (nameDefault == null || nameDefault.isBlank()) ? "Local Bank" : nameDefault;
            return m;
        });
    }

    public long balance(String benchId, UUID player) {
        return data.balances.getOrDefault(benchId, Map.of()).getOrDefault(player, 0L);
    }

    public long totalDeposits(String benchId) {
        Map<UUID, Long> m = data.balances.get(benchId);
        if (m == null) return 0;
        long sum = 0;
        for (long v : m.values()) sum += Math.max(0, v);
        return sum;
    }

    public Set<UUID> depositors(String benchId) {
        Map<UUID, Long> m = data.balances.get(benchId);
        if (m == null) return Set.of();
        Set<UUID> out = new HashSet<>();
        for (var e : m.entrySet()) if (e.getValue() != null && e.getValue() > 0) out.add(e.getKey());
        return out;
    }

    public boolean isPresident(BenchBankStorage.BankMeta meta, UUID player) {
        return meta != null && meta.president != null && meta.president.equals(player);
    }

    public boolean deposit(Player p, String benchId, BenchBankStorage.BankMeta meta, long units) {
        if (!mpc.isAvailable()) {
            p.sendMessage("§cMultiPolarCurrency not available.");
            return false;
        }
        if (units <= 0) return false;

        long removed = mpc.removePhysical(p, meta.currency, units);
        if (removed < units) {
            if (removed > 0) mpc.givePhysical(p, meta.currency, removed);
            p.sendMessage("§cYou don't have enough " + meta.currency + " coins.");
            return false;
        }

        data.balances.putIfAbsent(benchId, new HashMap<>());
        Map<UUID, Long> m = data.balances.get(benchId);
        m.put(p.getUniqueId(), m.getOrDefault(p.getUniqueId(), 0L) + units);

        meta.reserves += units;

        p.sendMessage("§aDeposited §f" + units + " " + meta.currency + "§a into §f" + meta.name + "§a.");
        checkReserveWarnings(meta, benchId);

        save();
        return true;
    }

    public boolean withdraw(Player p, String benchId, BenchBankStorage.BankMeta meta, long units) {
        if (!mpc.isAvailable()) {
            p.sendMessage("§cMultiPolarCurrency not available.");
            return false;
        }
        if (units <= 0) return false;

        long bal = balance(benchId, p.getUniqueId());
        if (bal < units) {
            p.sendMessage("§cInsufficient bank balance.");
            return false;
        }

        if (meta.reserves < units) {
            p.sendMessage("§cThe bank cannot satisfy that withdrawal right now (low reserves).");
            notifyPresident(meta, "§cLiquidity failure: §f" + p.getName() + "§c tried to withdraw §f" + units + " " + meta.currency
                    + "§c but reserves are only §f" + meta.reserves + "§c.");
            broadcastToDepositors(benchId, "§c🚨 " + meta.name + " liquidity event: a withdrawal could not be satisfied due to low reserves.");
            return false;
        }

        boolean paid = mpc.givePhysical(p, meta.currency, units);
        if (!paid) {
            p.sendMessage("§cCould not mint payout (currency missing?).");
            return false;
        }

        Map<UUID, Long> m = data.balances.computeIfAbsent(benchId, k -> new HashMap<>());
        m.put(p.getUniqueId(), bal - units);

        meta.reserves -= units;

        p.sendMessage("§aWithdrew §f" + units + " " + meta.currency + "§a from §f" + meta.name + "§a.");
        checkReserveWarnings(meta, benchId);

        save();
        return true;
    }

    public void adjustDepositApr(Player p, BenchBankStorage.BankMeta meta, double delta) {
        double next = meta.depositApr + delta;
        if (!Double.isFinite(next)) return;
        if (next < 0) next = 0;
        if (next > 0.10) next = 0.10;
        meta.depositApr = next;
        p.sendMessage("§6Deposit APR now: §f" + String.format(Locale.US, "%.1f%%", meta.depositApr * 100.0));
        save();
    }

    private void checkReserveWarnings(BenchBankStorage.BankMeta meta, String benchId) {
        long reserves = meta.reserves;
        long deposits = totalDeposits(benchId);
        double ratio = (deposits <= 0) ? 1.0 : ((double) reserves / (double) deposits);

        if (reserves < meta.lowReserveAmount || ratio < meta.lowReserveRatio) {
            notifyPresident(meta,
                    "§e⚠ Reserves low at §f" + meta.name + "§e: §f" + reserves + " " + meta.currency
                            + "§e (ratio §f" + String.format(Locale.US, "%.2f", ratio) + "§e).");
        }
    }

    private void notifyPresident(BenchBankStorage.BankMeta meta, String msg) {
        if (meta.president == null) return;
        Player pres = Bukkit.getPlayer(meta.president);
        if (pres != null && pres.isOnline()) pres.sendMessage(msg);
    }

    private void broadcastToDepositors(String benchId, String msg) {
        for (UUID u : depositors(benchId)) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && p.isOnline()) p.sendMessage(msg);
        }
    }

    public int postDailyInterest(LocalDate date) {
        // Daily rate: APR / 365.0
        int creditedAccounts = 0;

        for (var entry : data.balances.entrySet()) {
            String benchId = entry.getKey();
            Map<UUID, Long> acct = entry.getValue();
            if (acct == null || acct.isEmpty()) continue;

            BenchBankStorage.BankMeta meta = data.meta.get(benchId);
            if (meta == null) continue;

            double apr = meta.depositApr;
            if (!Double.isFinite(apr) || apr <= 0.0) continue;

            double dailyRate = apr / 365.0;

            boolean changedAny = false;

            for (var be : acct.entrySet()) {
                Long balObj = be.getValue();
                long bal = (balObj == null) ? 0L : balObj;
                if (bal <= 0) continue;

                long interest = (long) Math.floor(bal * dailyRate);
                if (interest <= 0) continue;

                be.setValue(bal + interest);
                creditedAccounts++;
                changedAny = true;
            }

            // NOTE: We intentionally DO NOT modify meta.reserves here.
            // Interest increases what the bank OWES, not what it HAS.
            if (changedAny) {
                // optional: you could log benchId, but keep quiet by default
            }
        }

        if (creditedAccounts > 0) save();
        return creditedAccounts;
    }

}

package com.brandon.bankersandbonds.bank;

import com.brandon.bankersandbonds.mpc.MpcHook;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.LocalDate;
import java.util.*;

public final class BenchBankService {

    private final MpcHook mpc;
    private final BenchBankStorage storage;
    private final BenchBankStorage.Data data;

    public BenchBankService(JavaPlugin plugin, MpcHook mpc) {
        this.mpc = mpc;
        this.storage = new BenchBankStorage(plugin);
        this.data = storage.load();
    }

    public void save() {
        storage.save(data);
    }

    public BenchBankStorage.BankMeta meta(
            String benchId,
            UUID presidentDefault,
            String currencyDefault,
            String nameDefault
    ) {
        return data.meta.computeIfAbsent(benchId, k -> {
            BenchBankStorage.BankMeta m =
                    new BenchBankStorage.BankMeta();

            m.president = presidentDefault;
            m.currency =
                    (currencyDefault == null || currencyDefault.isBlank())
                            ? "SHEKEL"
                            : currencyDefault.toUpperCase(Locale.ROOT);
            m.name =
                    (nameDefault == null || nameDefault.isBlank())
                            ? "Local Bank"
                            : nameDefault;
            return m;
        });
    }

    public long balance(String benchId, UUID player) {
        return data.balances
                .getOrDefault(benchId, Map.of())
                .getOrDefault(player, 0L);
    }

    public long balance(String benchId, UUID player, String code) {
        BenchBankStorage.BankMeta meta = data.meta.get(benchId);
        if (meta == null || code == null) return 0L;
        String currency = code.trim().toUpperCase(Locale.ROOT);
        if (currency.equalsIgnoreCase(meta.currency)) return balance(benchId, player);
        return data.fxBalances.getOrDefault(benchId, Map.of())
                .getOrDefault(currency, Map.of()).getOrDefault(player, 0L);
    }

    public long totalDeposits(String benchId, String code) {
        BenchBankStorage.BankMeta meta = data.meta.get(benchId);
        if (meta == null || code == null) return 0L;
        if (code.equalsIgnoreCase(meta.currency)) return totalDeposits(benchId);
        long total = 0L;
        for (long value : data.fxBalances.getOrDefault(benchId, Map.of())
                .getOrDefault(code.trim().toUpperCase(Locale.ROOT), Map.of()).values()) {
            total = safeAdd(total, Math.max(0L, value));
        }
        return total;
    }

    public long totalDeposits(String benchId) {
        Map<UUID, Long> accounts = data.balances.get(benchId);
        if (accounts == null) return 0L;

        long sum = 0L;
        for (long value : accounts.values()) {
            sum = safeAdd(sum, Math.max(0L, value));
        }
        return sum;
    }

    public Set<UUID> depositors(String benchId) {
        Map<UUID, Long> accounts = data.balances.get(benchId);
        if (accounts == null) return Set.of();

        Set<UUID> out = new HashSet<>();
        for (Map.Entry<UUID, Long> entry : accounts.entrySet()) {
            Long value = entry.getValue();
            if (value != null && value > 0L) {
                out.add(entry.getKey());
            }
        }
        return out;
    }

    public boolean isPresident(
            BenchBankStorage.BankMeta meta,
            UUID player
    ) {
        return meta != null
                && meta.president != null
                && meta.president.equals(player);
    }

    public long reserve(String benchId, String code) {
        BenchBankStorage.BankMeta meta = data.meta.get(benchId);
        return meta == null ? 0L : meta.reserve(code);
    }

    public boolean hasReserve(
            String benchId,
            String code,
            long units
    ) {
        return units > 0L && reserve(benchId, code) >= units;
    }

    public void addReserve(
            String benchId,
            String code,
            long units
    ) {
        BenchBankStorage.BankMeta meta = data.meta.get(benchId);
        if (meta == null || units <= 0L) return;
        meta.addReserve(code, units);
    }

    public boolean removeReserve(
            String benchId,
            String code,
            long units
    ) {
        BenchBankStorage.BankMeta meta = data.meta.get(benchId);
        return meta != null && meta.removeReserve(code, units);
    }

    private Map<UUID, Long> accounts(String benchId, BenchBankStorage.BankMeta meta, String code) {
        if (code.equalsIgnoreCase(meta.currency))
            return data.balances.computeIfAbsent(benchId, ignored -> new HashMap<>());
        return data.fxBalances.computeIfAbsent(benchId, ignored -> new HashMap<>())
                .computeIfAbsent(code, ignored -> new HashMap<>());
    }

    public boolean deposit(Player player, String benchId, BenchBankStorage.BankMeta meta, long units) {
        return deposit(player, benchId, meta, meta.currency, units);
    }

    public boolean deposit(Player player, String benchId, BenchBankStorage.BankMeta meta,
                           String currency, long units) {
        if (!mpc.isAvailable()) {
            player.sendMessage("§cMultiPolarCurrency not available.");
            return false;
        }
        String code = enabledCode(currency);
        if (code == null || units <= 0L) {
            player.sendMessage("§cInvalid or disabled currency/amount.");
            return false;
        }
        Map<UUID, Long> ledger = accounts(benchId, meta, code);
        long old = ledger.getOrDefault(player.getUniqueId(), 0L);
        long reserve = meta.reserve(code);
        if (old < 0 || old > Long.MAX_VALUE - units || reserve > Long.MAX_VALUE - units) {
            player.sendMessage("§cBank ledger cannot hold that amount.");
            return false;
        }
        long removed = mpc.removePhysical(player, code, units);
        if (removed < units) {
            if (removed > 0) mpc.givePhysical(player, code, removed);
            player.sendMessage("§cYou don't have enough " + code + " coins.");
            return false;
        }
        ledger.put(player.getUniqueId(), old + units);
        meta.addReserve(code, units);
        player.sendMessage("§aDeposited §f" + units + " " + code + "§a into §f" + meta.name + "§a.");
        checkReserveWarnings(meta, benchId, code);
        save();
        return true;
    }

    public boolean withdraw(Player player, String benchId, BenchBankStorage.BankMeta meta, long units) {
        return withdraw(player, benchId, meta, meta.currency, units);
    }

    public boolean withdraw(Player player, String benchId, BenchBankStorage.BankMeta meta,
                            String currency, long units) {
        if (!mpc.isAvailable()) {
            player.sendMessage("§cMultiPolarCurrency not available.");
            return false;
        }
        String code = enabledCode(currency);
        if (code == null || units <= 0L) {
            player.sendMessage("§cInvalid or disabled currency/amount.");
            return false;
        }
        long playerBalance = balance(benchId, player.getUniqueId(), code);
        if (playerBalance < units) {
            player.sendMessage("§cInsufficient " + code + " bank balance.");
            return false;
        }
        long available = meta.reserve(code);
        if (available < units) {
            player.sendMessage("§cThe bank cannot satisfy that " + code + " withdrawal (low reserves).");
            notifyPresident(meta, "§cLiquidity failure: §f" + player.getName()
                    + "§c requested §f" + units + " " + code + "§c; reserves: §f" + available + "§c.");
            broadcastToDepositors(benchId,
                    "§c" + meta.name + " liquidity event: a " + code + " withdrawal could not be satisfied.");
            return false;
        }
        // The server handles bank transactions on its main thread.
        if (!mpc.givePhysical(player, code, units)) {
            player.sendMessage("§cCould not create the physical payout.");
            return false;
        }
        Map<UUID, Long> ledger = accounts(benchId, meta, code);
        ledger.put(player.getUniqueId(), playerBalance - units);
        meta.removeReserve(code, units);
        player.sendMessage("§aWithdrew §f" + units + " " + code + "§a from §f" + meta.name + "§a.");
        checkReserveWarnings(meta, benchId, code);
        save();
        return true;
    }

    private String enabledCode(String code) {
        if (code == null) return null;
        for (String enabled : mpc.listEnabledCurrencyCodes())
            if (enabled.equalsIgnoreCase(code.trim())) return enabled.toUpperCase(Locale.ROOT);
        return null;
    }

    public void adjustDepositApr(
            Player player,
            BenchBankStorage.BankMeta meta,
            double delta
    ) {
        double next = meta.depositApr + delta;
        if (!Double.isFinite(next)) return;

        if (next < 0.0) next = 0.0;
        if (next > 0.10) next = 0.10;

        meta.depositApr = next;

        player.sendMessage(
                "§6Deposit APR now: §f"
                        + String.format(
                        Locale.US,
                        "%.1f%%",
                        meta.depositApr * 100.0
                )
        );
        save();
    }

    private void checkReserveWarnings(
            BenchBankStorage.BankMeta meta,
            String benchId, String code
    ) {
        long nativeReserves = meta.reserve(code);
        long deposits = totalDeposits(benchId, code);

        double ratio =
                deposits <= 0L
                        ? 1.0
                        : (double) nativeReserves / (double) deposits;

        if (nativeReserves < meta.lowReserveAmount
                || ratio < meta.lowReserveRatio) {

            notifyPresident(
                    meta,
                    "§e⚠ Reserves low at §f"
                            + meta.name
                            + "§e: §f"
                            + nativeReserves
                            + " "
                            + code
                            + "§e (ratio §f"
                            + String.format(Locale.US, "%.2f", ratio)
                            + "§e)."
            );
        }
    }

    private void notifyPresident(
            BenchBankStorage.BankMeta meta,
            String message
    ) {
        if (meta.president == null) return;

        Player president = Bukkit.getPlayer(meta.president);
        if (president != null && president.isOnline()) {
            president.sendMessage(message);
        }
    }

    private void broadcastToDepositors(
            String benchId,
            String message
    ) {
        for (UUID uuid : depositors(benchId)) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                player.sendMessage(message);
            }
        }
    }

    public int postDailyInterest(LocalDate date) {
        int creditedAccounts = 0;

        Set<String> benchIds = new HashSet<>(data.balances.keySet());
        benchIds.addAll(data.fxBalances.keySet());
        for (String benchId : benchIds) {
            Map<UUID, Long> accounts = data.balances.get(benchId);

            if (accounts == null) accounts = Map.of();

            BenchBankStorage.BankMeta meta =
                    data.meta.get(benchId);
            if (meta == null) continue;

            double apr = meta.depositApr;
            if (!Double.isFinite(apr) || apr <= 0.0) continue;

            double dailyRate = apr / 365.0;

            for (Map.Entry<UUID, Long> balanceEntry
                    : accounts.entrySet()) {

                Long storedBalance = balanceEntry.getValue();
                long accountBalance =
                        storedBalance == null ? 0L : storedBalance;

                if (accountBalance <= 0L) continue;

                long interest =
                        (long) Math.floor(accountBalance * dailyRate);

                if (interest <= 0L) continue;

                balanceEntry.setValue(
                        safeAdd(accountBalance, interest)
                );
                creditedAccounts++;
            }

            Map<String, Map<UUID, Long>> fx = data.fxBalances.getOrDefault(benchId, Map.of());
            for (Map<UUID, Long> foreignAccounts : fx.values()) {
                for (Map.Entry<UUID, Long> balanceEntry : foreignAccounts.entrySet()) {
                    long accountBalance = balanceEntry.getValue() == null ? 0L : balanceEntry.getValue();
                    if (accountBalance <= 0L) continue;
                    long interest = (long) Math.floor(accountBalance * dailyRate);
                    if (interest <= 0L) continue;
                    balanceEntry.setValue(safeAdd(accountBalance, interest));
                    creditedAccounts++;
                }
            }

            // Interest increases bank liabilities, not reserves.
        }

        if (creditedAccounts > 0) save();
        return creditedAccounts;
    }

    private static long safeAdd(long left, long right) {
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException ex) {
            return Long.MAX_VALUE;
        }
    }
}
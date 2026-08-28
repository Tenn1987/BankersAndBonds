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

    public boolean deposit(
            Player player,
            String benchId,
            BenchBankStorage.BankMeta meta,
            long units
    ) {
        if (!mpc.isAvailable()) {
            player.sendMessage("§cMultiPolarCurrency not available.");
            return false;
        }
        if (units <= 0L) return false;

        long removed =
                mpc.removePhysical(player, meta.currency, units);

        if (removed < units) {
            if (removed > 0L) {
                mpc.givePhysical(player, meta.currency, removed);
            }
            player.sendMessage(
                    "§cYou don't have enough "
                            + meta.currency
                            + " coins."
            );
            return false;
        }

        Map<UUID, Long> accounts = data.balances.computeIfAbsent(
                benchId,
                ignored -> new HashMap<>()
        );

        long oldBalance =
                accounts.getOrDefault(player.getUniqueId(), 0L);
        accounts.put(
                player.getUniqueId(),
                safeAdd(oldBalance, units)
        );

        meta.addReserve(meta.currency, units);

        player.sendMessage(
                "§aDeposited §f"
                        + units
                        + " "
                        + meta.currency
                        + "§a into §f"
                        + meta.name
                        + "§a."
        );

        checkReserveWarnings(meta, benchId);
        save();
        return true;
    }

    public boolean withdraw(
            Player player,
            String benchId,
            BenchBankStorage.BankMeta meta,
            long units
    ) {
        if (!mpc.isAvailable()) {
            player.sendMessage("§cMultiPolarCurrency not available.");
            return false;
        }
        if (units <= 0L) return false;

        long playerBalance =
                balance(benchId, player.getUniqueId());

        if (playerBalance < units) {
            player.sendMessage("§cInsufficient bank balance.");
            return false;
        }

        long nativeReserve = meta.reserve(meta.currency);
        if (nativeReserve < units) {
            player.sendMessage(
                    "§cThe bank cannot satisfy that withdrawal right now "
                            + "(low reserves)."
            );

            notifyPresident(
                    meta,
                    "§cLiquidity failure: §f"
                            + player.getName()
                            + "§c tried to withdraw §f"
                            + units
                            + " "
                            + meta.currency
                            + "§c but reserves are only §f"
                            + nativeReserve
                            + "§c."
            );

            broadcastToDepositors(
                    benchId,
                    "§c🚨 "
                            + meta.name
                            + " liquidity event: a withdrawal could not "
                            + "be satisfied due to low reserves."
            );
            return false;
        }

        boolean paid =
                mpc.givePhysical(player, meta.currency, units);

        if (!paid) {
            player.sendMessage(
                    "§cCould not create the physical payout "
                            + "(currency missing?)."
            );
            return false;
        }

        Map<UUID, Long> accounts = data.balances.computeIfAbsent(
                benchId,
                ignored -> new HashMap<>()
        );
        accounts.put(
                player.getUniqueId(),
                playerBalance - units
        );

        if (!meta.removeReserve(meta.currency, units)) {
            // Defensive rollback. This should be unreachable because the
            // reserve was checked before the payout.
            accounts.put(player.getUniqueId(), playerBalance);
            mpc.removePhysical(player, meta.currency, units);
            player.sendMessage(
                    "§cWithdrawal failed because the reserve ledger changed."
            );
            return false;
        }

        player.sendMessage(
                "§aWithdrew §f"
                        + units
                        + " "
                        + meta.currency
                        + "§a from §f"
                        + meta.name
                        + "§a."
        );

        checkReserveWarnings(meta, benchId);
        save();
        return true;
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
            String benchId
    ) {
        long nativeReserves = meta.reserve(meta.currency);
        long deposits = totalDeposits(benchId);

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
                            + meta.currency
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

        for (Map.Entry<String, Map<UUID, Long>> entry
                : data.balances.entrySet()) {

            String benchId = entry.getKey();
            Map<UUID, Long> accounts = entry.getValue();

            if (accounts == null || accounts.isEmpty()) continue;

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
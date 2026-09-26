package com.brandon.bankersandbonds.bank;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class BenchBankStorage {

    private final JavaPlugin plugin;
    private final File file;

    public BenchBankStorage(JavaPlugin plugin) {
        this.plugin = plugin;
        if (!plugin.getDataFolder().exists()) {
            //noinspection ResultOfMethodCallIgnored
            plugin.getDataFolder().mkdirs();
        }
        this.file = new File(plugin.getDataFolder(), "bench_banks.yml");
    }

    public static final class Data {
        // benchId -> bank meta
        public final Map<String, BankMeta> meta = new HashMap<>();
        // benchId -> playerUuid -> native-currency deposit balance
        public final Map<String, Map<UUID, Long>> balances = new HashMap<>();
        // benchId -> currency -> playerUuid -> balance (other than the original bank currency)
        public final Map<String, Map<String, Map<UUID, Long>>> fxBalances = new HashMap<>();
    }

    public static final class BankMeta {
        public UUID president;
        public String currency = "SHEKEL";
        public String name = "Local Bank";

        // Currency code -> units physically held by this bench bank.
        public final Map<String, Long> reserves = new HashMap<>();

        public double depositApr = 0.02;      // 0..0.10
        public double spreadPct = 0.10;      // 0..0.50
        public long lowReserveAmount = 200;   // native reserve warning threshold
        public double lowReserveRatio = 0.25; // native reserves/native deposits

        public long reserve(String code) {
            String normalized = normalizeCode(code);
            if (normalized == null) return 0L;
            return Math.max(0L, reserves.getOrDefault(normalized, 0L));
        }

        public void addReserve(String code, long units) {
            String normalized = normalizeCode(code);
            if (normalized == null || units <= 0L) return;
            reserves.merge(normalized, units, BenchBankStorage::safeAdd);
        }

        public boolean removeReserve(String code, long units) {
            String normalized = normalizeCode(code);
            if (normalized == null || units <= 0L) return false;

            long current = reserve(normalized);
            if (current < units) return false;

            long next = current - units;
            if (next == 0L) {
                reserves.remove(normalized);
            } else {
                reserves.put(normalized, next);
            }
            return true;
        }
    }

    public Data load() {
        Data d = new Data();
        if (!file.exists()) return d;

        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);

        ConfigurationSection ms = yml.getConfigurationSection("banks");
        if (ms != null) {
            for (String benchId : ms.getKeys(false)) {
                ConfigurationSection b = ms.getConfigurationSection(benchId);
                if (b == null) continue;

                BankMeta m = new BankMeta();
                m.name = b.getString("name", "Local Bank");
                m.currency = Optional.ofNullable(normalizeCode(
                        b.getString("currency", "SHEKEL")
                )).orElse("SHEKEL");

                // New format:
                // reserves:
                //   SHEKEL: 2563
                //   $: 97
                ConfigurationSection reserveSection =
                        b.getConfigurationSection("reserves");

                if (reserveSection != null) {
                    for (String code : reserveSection.getKeys(false)) {
                        String normalized = normalizeCode(code);
                        if (normalized == null) continue;

                        long amount = Math.max(
                                0L,
                                reserveSection.getLong(code, 0L)
                        );
                        if (amount > 0L) {
                            m.reserves.put(normalized, amount);
                        }
                    }
                } else {
                    // Legacy format:
                    // reserves: 2563
                    // Treat the scalar as the native-currency reserve.
                    long legacyReserve = Math.max(
                            0L,
                            b.getLong("reserves", 0L)
                    );
                    if (legacyReserve > 0L) {
                        m.reserves.put(m.currency, legacyReserve);
                    }
                }

                String pres = b.getString("president", null);
                if (pres != null && !pres.isBlank()) {
                    try {
                        m.president = UUID.fromString(pres);
                    } catch (IllegalArgumentException ignored) {
                        // Leave president unset if stored UUID is invalid.
                    }
                }

                m.depositApr = clamp(
                        b.getDouble("depositApr", 0.02),
                        0.0,
                        0.10
                );
                m.spreadPct = clamp(
                        b.getDouble("spreadPct", 0.10),
                        0.0,
                        0.50
                );
                m.lowReserveAmount = Math.max(
                        0L,
                        b.getLong("lowReserveAmount", 200L)
                );
                m.lowReserveRatio = clamp(
                        b.getDouble("lowReserveRatio", 0.25),
                        0.0,
                        1.0
                );

                d.meta.put(benchId, m);
            }
        }

        ConfigurationSection bs = yml.getConfigurationSection("balances");
        if (bs != null) {
            for (String benchId : bs.getKeys(false)) {
                ConfigurationSection b = bs.getConfigurationSection(benchId);
                if (b == null) continue;

                Map<UUID, Long> map = new HashMap<>();
                for (String pid : b.getKeys(false)) {
                    try {
                        UUID pu = UUID.fromString(pid);
                        long bal = b.getLong(pid, 0L);
                        if (bal > 0L) map.put(pu, bal);
                    } catch (IllegalArgumentException ignored) {
                        // Ignore malformed account UUIDs.
                    }
                }
                d.balances.put(benchId, map);
            }
        }

        ConfigurationSection fx = yml.getConfigurationSection("fxBalances");
        if (fx != null) for (String benchId : fx.getKeys(false)) {
            ConfigurationSection currencies = fx.getConfigurationSection(benchId);
            if (currencies == null) continue;
            Map<String, Map<UUID, Long>> byCurrency = new HashMap<>();
            for (String code : currencies.getKeys(false)) {
                ConfigurationSection accounts = currencies.getConfigurationSection(code);
                String normalized = normalizeCode(code);
                if (accounts == null || normalized == null) continue;
                Map<UUID, Long> amounts = new HashMap<>();
                for (String id : accounts.getKeys(false)) {
                    try {
                        UUID uuid = UUID.fromString(id);
                        long value = accounts.getLong(id, 0L);
                        if (value > 0) amounts.put(uuid, value);
                    } catch (IllegalArgumentException ignored) { }
                }
                byCurrency.put(normalized, amounts);
            }
            d.fxBalances.put(benchId, byCurrency);
        }

        return d;
    }

    public void save(Data d) {
        YamlConfiguration yml = new YamlConfiguration();

        ConfigurationSection ms = yml.createSection("banks");
        for (Map.Entry<String, BankMeta> e : d.meta.entrySet()) {
            ConfigurationSection b = ms.createSection(e.getKey());
            BankMeta m = e.getValue();

            b.set("name", m.name);
            b.set("currency", m.currency);

            ConfigurationSection reserveSection =
                    b.createSection("reserves");

            List<String> codes = new ArrayList<>(m.reserves.keySet());
            codes.sort(String.CASE_INSENSITIVE_ORDER);

            for (String code : codes) {
                long amount = m.reserve(code);
                if (amount > 0L) {
                    reserveSection.set(code, amount);
                }
            }

            b.set(
                    "president",
                    m.president == null ? null : m.president.toString()
            );
            b.set("depositApr", m.depositApr);
            b.set("spreadPct", m.spreadPct);
            b.set("lowReserveAmount", m.lowReserveAmount);
            b.set("lowReserveRatio", m.lowReserveRatio);
        }

        ConfigurationSection bs = yml.createSection("balances");
        for (Map.Entry<String, Map<UUID, Long>> e : d.balances.entrySet()) {
            ConfigurationSection b = bs.createSection(e.getKey());
            for (Map.Entry<UUID, Long> be : e.getValue().entrySet()) {
                long balance = be.getValue() == null ? 0L : be.getValue();
                if (balance > 0L) {
                    b.set(be.getKey().toString(), balance);
                }
            }
        }

        ConfigurationSection fx = yml.createSection("fxBalances");
        for (Map.Entry<String, Map<String, Map<UUID, Long>>> e : d.fxBalances.entrySet()) {
            ConfigurationSection currencies = fx.createSection(e.getKey());
            for (Map.Entry<String, Map<UUID, Long>> c : e.getValue().entrySet()) {
                ConfigurationSection accounts = currencies.createSection(c.getKey());
                for (Map.Entry<UUID, Long> account : c.getValue().entrySet()) {
                    if (account.getValue() != null && account.getValue() > 0)
                        accounts.set(account.getKey().toString(), account.getValue());
                }
            }
        }

        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe(
                    "Failed to save bench_banks.yml: " + ex.getMessage()
            );
        }
    }

    private static String normalizeCode(String code) {
        if (code == null || code.isBlank()) return null;
        return code.trim().toUpperCase(Locale.ROOT);
    }

    private static long safeAdd(long left, long right) {
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException ex) {
            return Long.MAX_VALUE;
        }
    }

    private static double clamp(double v, double min, double max) {
        if (!Double.isFinite(v)) return min;
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }
}
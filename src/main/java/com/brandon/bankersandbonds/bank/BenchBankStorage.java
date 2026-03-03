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
        // benchId -> playerUuid -> balance
        public final Map<String, Map<UUID, Long>> balances = new HashMap<>();
    }

    public static final class BankMeta {
        public UUID president;
        public String currency = "SHEKEL";
        public String name = "Local Bank";

        public long reserves = 0;

        public double depositApr = 0.02;      // 0..0.10
        public long lowReserveAmount = 200;   // warn if reserves < this
        public double lowReserveRatio = 0.25; // warn if reserves/totalDeposits < this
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
                m.currency = b.getString("currency", "SHEKEL").toUpperCase(Locale.ROOT);
                m.reserves = b.getLong("reserves", 0L);

                String pres = b.getString("president", null);
                if (pres != null && !pres.isBlank()) {
                    try { m.president = UUID.fromString(pres); } catch (Exception ignored) {}
                }

                m.depositApr = clamp(b.getDouble("depositApr", 0.02), 0.0, 0.10);
                m.lowReserveAmount = Math.max(0, b.getLong("lowReserveAmount", 200L));
                m.lowReserveRatio = clamp(b.getDouble("lowReserveRatio", 0.25), 0.0, 1.0);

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
                        if (bal > 0) map.put(pu, bal);
                    } catch (Exception ignored) {}
                }
                d.balances.put(benchId, map);
            }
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
            b.set("reserves", m.reserves);
            b.set("president", m.president == null ? null : m.president.toString());
            b.set("depositApr", m.depositApr);
            b.set("lowReserveAmount", m.lowReserveAmount);
            b.set("lowReserveRatio", m.lowReserveRatio);
        }

        ConfigurationSection bs = yml.createSection("balances");
        for (Map.Entry<String, Map<UUID, Long>> e : d.balances.entrySet()) {
            ConfigurationSection b = bs.createSection(e.getKey());
            for (Map.Entry<UUID, Long> be : e.getValue().entrySet()) {
                b.set(be.getKey().toString(), be.getValue());
            }
        }

        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Failed to save bench_banks.yml: " + ex.getMessage());
        }
    }

    private static double clamp(double v, double min, double max) {
        if (!Double.isFinite(v)) return min;
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }
}

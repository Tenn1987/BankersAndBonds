package com.brandon.bankersandbonds.bank;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Posts deposit interest at REAL-WORLD midnight in America/Chicago.
 *
 * - Adds interest to depositor ledgers (balances) only
 * - Does NOT increase bank reserves
 * - Uses a persistent lastRunDate to prevent double-posting on restart
 */
public final class BankInterestScheduler {

    private static final ZoneId ZONE = ZoneId.of("America/Chicago");
    private static final DateTimeFormatter FMT = DateTimeFormatter.ISO_LOCAL_DATE;

    private final JavaPlugin plugin;
    private final BenchBankService bank;
    private final File file;

    private int taskId = -1;

    public BankInterestScheduler(JavaPlugin plugin, BenchBankService bank) {
        this.plugin = plugin;
        this.bank = bank;

        if (!plugin.getDataFolder().exists()) {
            //noinspection ResultOfMethodCallIgnored
            plugin.getDataFolder().mkdirs();
        }
        this.file = new File(plugin.getDataFolder(), "bank_interest.yml");
    }

    public void start() {
        stop();
        scheduleNextMidnightRun();
    }

    public void stop() {
        if (taskId != -1) {
            Bukkit.getScheduler().cancelTask(taskId);
            taskId = -1;
        }
    }

    private void scheduleNextMidnightRun() {
        long delayTicks = computeTicksUntilNextMidnight();
        // Run once at next midnight, then re-schedule itself each time.
        taskId = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            tryPostInterestIfDue();
            scheduleNextMidnightRun();
        }, delayTicks).getTaskId();

        plugin.getLogger().info("[BankInterest] Next interest post in ~" + (delayTicks / 20L) + " seconds (real midnight " + ZONE + ").");
    }

    private void tryPostInterestIfDue() {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate last = readLastRunDate();

        if (last != null && last.equals(today)) {
            // already posted today
            return;
        }

        int credited = bank.postDailyInterest(today);

        writeLastRunDate(today);

        plugin.getLogger().info("[BankInterest] Posted daily interest for " + today + " (" + ZONE + "). Accounts credited: " + credited);
    }

    private LocalDate readLastRunDate() {
        if (!file.exists()) return null;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        String s = yml.getString("lastRunDate", null);
        if (s == null || s.isBlank()) return null;
        try {
            return LocalDate.parse(s, FMT);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void writeLastRunDate(LocalDate d) {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("lastRunDate", d.format(FMT));
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("[BankInterest] Failed to save bank_interest.yml: " + ex.getMessage());
        }
    }

    private long computeTicksUntilNextMidnight() {
        ZonedDateTime now = ZonedDateTime.now(ZONE);
        ZonedDateTime nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(ZONE);

        Duration dur = Duration.between(now, nextMidnight);
        long seconds = Math.max(5, dur.getSeconds()); // never schedule 0
        return seconds * 20L;
    }
}

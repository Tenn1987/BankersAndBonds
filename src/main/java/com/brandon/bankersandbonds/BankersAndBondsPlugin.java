package com.brandon.bankersandbonds;

import com.brandon.bankersandbonds.bab.BabHook;
import com.brandon.bankersandbonds.bank.BankInterestScheduler;
import com.brandon.bankersandbonds.bank.BenchBankService;
import com.brandon.bankersandbonds.bench.BankerBenchCommand;
import com.brandon.bankersandbonds.bench.BankerBenchListener;
import com.brandon.bankersandbonds.gui.BankManagementGUIListener;
import com.brandon.bankersandbonds.gui.BankerGUIListener;
import com.brandon.bankersandbonds.gui.BankerSessionManager;
import com.brandon.bankersandbonds.mpc.MpcHook;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.java.JavaPlugin;

public final class BankersAndBondsPlugin extends JavaPlugin {

    private NamespacedKey benchKey;
    private NamespacedKey benchIdKey;
    private NamespacedKey benchOwnerKey;

    private BabHook babHook;
    private MpcHook mpcHook;

    // 👇 store scheduler so we can stop it on disable
    private BankInterestScheduler interestScheduler;

    @Override
    public void onEnable() {

        this.benchKey = new NamespacedKey(this, "bab_banker");
        this.benchIdKey = new NamespacedKey(this, "bench_id");
        this.benchOwnerKey = new NamespacedKey(this, "bench_owner");

        this.babHook = new BabHook();
        this.mpcHook = new MpcHook(this);

        // ✅ Session manager
        BankerSessionManager sessions = new BankerSessionManager(this);

        // ✅ Bank service (MUST be created before scheduler)
        BenchBankService bankService = new BenchBankService(this, mpcHook);

        // ✅ Start interest scheduler AFTER bankService exists
        this.interestScheduler = new BankInterestScheduler(this, bankService);
        this.interestScheduler.start();

        // Bench listener
        getServer().getPluginManager().registerEvents(
                new BankerBenchListener(this, benchKey, benchIdKey, benchOwnerKey, sessions),
                this
        );

        // Main banker GUI
        getServer().getPluginManager().registerEvents(
                new BankerGUIListener(this, sessions, babHook, mpcHook, bankService),
                this
        );

        // Management GUI
        getServer().getPluginManager().registerEvents(
                new BankManagementGUIListener(this, sessions, bankService),
                this
        );

        if (getCommand("bankerbench") != null) {
            getCommand("bankerbench").setExecutor(
                    new BankerBenchCommand(this, benchKey, benchIdKey)
            );
        }

        getLogger().info("BankersAndBonds enabled"
                + " | BaB hook: " + (babHook.isAvailable() ? "OK" : "missing")
                + " | MPC hook: " + (mpcHook.isAvailable() ? "OK" : "missing"));
    }

    @Override
    public void onDisable() {
        if (interestScheduler != null) {
            interestScheduler.stop();
        }
    }

    public NamespacedKey benchKey() { return benchKey; }
    public NamespacedKey benchIdKey() { return benchIdKey; }
    public NamespacedKey benchOwnerKey() { return benchOwnerKey; }
}

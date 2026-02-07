package com.brandon.bankersandbonds;

import com.brandon.bankersandbonds.bab.BabHook;
import com.brandon.bankersandbonds.bench.BankerBenchCommand;
import com.brandon.bankersandbonds.bench.BankerBenchListener;
import com.brandon.bankersandbonds.gui.BankerGUIListener;
import com.brandon.bankersandbonds.gui.BankerSessionManager;
import com.brandon.bankersandbonds.mpc.MpcHook;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.java.JavaPlugin;

public final class BankersAndBondsPlugin extends JavaPlugin {

    private NamespacedKey benchKey;
    private NamespacedKey benchIdKey;

    private BabHook babHook;
    private MpcHook mpcHook;

    @Override
    public void onEnable() {
        this.benchKey = new NamespacedKey(this, "bab_banker");
        this.benchIdKey = new NamespacedKey(this, "bench_id");

        // Reflection hooks (no hard deps)
        this.babHook = new BabHook();
        this.mpcHook = new MpcHook(this);

        // Bench tag + open GUI
        getServer().getPluginManager().registerEvents(
                new BankerBenchListener(this, benchKey, benchIdKey),
                this
        );

        // GUI click handler + sessions
        BankerSessionManager sessions = new BankerSessionManager();
        getServer().getPluginManager().registerEvents(
                new BankerGUIListener(this, sessions, babHook, mpcHook),
                this
        );

        // Command
        getCommand("bankerbench").setExecutor(new BankerBenchCommand(this, benchKey, benchIdKey));

        getLogger().info("BankersAndBonds v0.1.0 enabled"
                + " | BaB hook: " + (babHook.isAvailable() ? "OK" : "missing")
                + " | MPC hook: " + (mpcHook.isAvailable() ? "OK" : "missing"));
    }

    public NamespacedKey benchKey() { return benchKey; }
    public NamespacedKey benchIdKey() { return benchIdKey; }
}

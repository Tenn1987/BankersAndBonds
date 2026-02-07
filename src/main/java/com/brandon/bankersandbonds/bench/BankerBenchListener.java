package com.brandon.bankersandbonds.bench;

import com.brandon.bankersandbonds.gui.BankerGUI;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.TileState;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class BankerBenchListener implements Listener {

    private final JavaPlugin plugin;
    private final NamespacedKey benchKey;
    private final NamespacedKey benchIdKey;

    public BankerBenchListener(JavaPlugin plugin,
                               NamespacedKey benchKey,
                               NamespacedKey benchIdKey) {
        this.plugin = plugin;
        this.benchKey = benchKey;
        this.benchIdKey = benchIdKey;
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getClickedBlock() == null) return;
        if (event.getClickedBlock().getType() != Material.LECTERN) return;

        if (!(event.getClickedBlock().getState() instanceof TileState tile)) return;

        Byte tagged = tile.getPersistentDataContainer()
                .get(benchKey, PersistentDataType.BYTE);

        if (tagged == null || tagged != (byte) 1) return;

        event.setCancelled(true);

        String benchId = tile.getPersistentDataContainer()
                .get(benchIdKey, PersistentDataType.STRING);

        BankerGUI.open(event.getPlayer());

    }
}

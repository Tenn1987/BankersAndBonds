package com.brandon.bankersandbonds.bench;

import com.brandon.bankersandbonds.gui.BankerGUI;
import com.brandon.bankersandbonds.gui.BankerSessionManager;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.TileState;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

public final class BankerBenchListener implements Listener {

    private final JavaPlugin plugin;
    private final NamespacedKey benchKey;
    private final NamespacedKey benchIdKey;
    private final NamespacedKey benchOwnerKey;
    private final BankerSessionManager sessions;

    public BankerBenchListener(JavaPlugin plugin,
                               NamespacedKey benchKey,
                               NamespacedKey benchIdKey,
                               NamespacedKey benchOwnerKey,
                               BankerSessionManager sessions) {
        this.plugin = plugin;
        this.benchKey = benchKey;
        this.benchIdKey = benchIdKey;
        this.benchOwnerKey = benchOwnerKey;
        this.sessions = sessions;
    }

    /**
     * MUST run even if BaB cancels interaction (plot protection),
     * otherwise non-founders never get context.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getClickedBlock() == null) return;
        if (event.getClickedBlock().getType() != Material.LECTERN) return;
        if (!(event.getClickedBlock().getState() instanceof TileState tile)) return;

        PersistentDataContainer pdc = tile.getPersistentDataContainer();

        Byte tagged = pdc.get(benchKey, PersistentDataType.BYTE);
        if (tagged == null || tagged != (byte) 1) return;

        event.setCancelled(true);

        // benchId
        String benchId = pdc.get(benchIdKey, PersistentDataType.STRING);
        if (benchId == null || benchId.isBlank()) {
            benchId = UUID.randomUUID().toString();
            pdc.set(benchIdKey, PersistentDataType.STRING, benchId);
        }

        // owner (first claim)
        UUID owner = null;
        String ownerStr = pdc.get(benchOwnerKey, PersistentDataType.STRING);
        if (ownerStr != null && !ownerStr.isBlank()) {
            try { owner = UUID.fromString(ownerStr); } catch (Exception ignored) {}
        }
        if (owner == null) {
            owner = event.getPlayer().getUniqueId();
            pdc.set(benchOwnerKey, PersistentDataType.STRING, owner.toString());
        }

        tile.update(true);

        // ✅ Bind to session AND persist on player
        sessions.bindBench(event.getPlayer(), benchId, owner);

        BankerGUI.open(event.getPlayer());
    }
}

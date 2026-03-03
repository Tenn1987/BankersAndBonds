package com.brandon.bankersandbonds.gui;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class BankerSessionManager {

    private final Map<UUID, BankerSession> sessions = new ConcurrentHashMap<>();

    // Player PDC keys (persistent across session recreation)
    private final NamespacedKey lastBenchIdKey;
    private final NamespacedKey lastBenchOwnerKey;

    public BankerSessionManager(JavaPlugin plugin) {
        this.lastBenchIdKey = new NamespacedKey(plugin, "last_bench_id");
        this.lastBenchOwnerKey = new NamespacedKey(plugin, "last_bench_owner");
    }

    public BankerSession getOrCreate(UUID playerId, String defaultFrom, String defaultTo) {
        return sessions.computeIfAbsent(playerId, id -> new BankerSession(defaultFrom, defaultTo, 50));
    }

    /**
     * Called by the bench listener on right-click.
     * Writes to BOTH session (fast) and Player PDC (robust).
     */
    public void bindBench(Player player, String benchId, UUID benchOwner) {
        UUID playerId = player.getUniqueId();

        BankerSession s = sessions.computeIfAbsent(playerId, id -> new BankerSession("SHEKEL", "JDN", 50));
        s.benchId = benchId;
        s.benchOwnerUuid = benchOwner;
        s.mode = BankerSession.Mode.BANK;

        // Persist last known bench on the player
        player.getPersistentDataContainer().set(lastBenchIdKey, PersistentDataType.STRING, benchId);
        player.getPersistentDataContainer().set(lastBenchOwnerKey, PersistentDataType.STRING, benchOwner.toString());
    }

    /**
     * Hydrate missing bench context from Player PDC.
     *
     * IMPORTANT:
     * - v0.5 only hydrated when benchId was missing, but we can also have the
     *   opposite case: benchId present but owner UUID missing (or stale),
     *   which causes the bank meta lookup key to change and makes balances/president
     *   "disappear".
     *
     * So we fill *whatever is missing*, not just benchId.
     */
    public void hydrateBenchFromPlayer(Player player, BankerSession s) {
        if (s == null || player == null) return;

        boolean needsBenchId = (s.benchId == null || s.benchId.isBlank());
        boolean needsOwner = (s.benchOwnerUuid == null);

        if (!needsBenchId && !needsOwner) return;

        String benchId = player.getPersistentDataContainer().get(lastBenchIdKey, PersistentDataType.STRING);
        String ownerStr = player.getPersistentDataContainer().get(lastBenchOwnerKey, PersistentDataType.STRING);

        // If we need a bench id and don't have one anywhere, stop.
        if (needsBenchId) {
            if (benchId == null || benchId.isBlank()) return;
            s.benchId = benchId;
        }

        if (needsOwner) {
            UUID owner = null;
            if (ownerStr != null && !ownerStr.isBlank()) {
                try { owner = UUID.fromString(ownerStr); } catch (Exception ignored) {}
            }
            if (owner == null) owner = player.getUniqueId();
            s.benchOwnerUuid = owner;
        }

        // If we got here, we have at least a benchId now; ensure bank mode.
        if (s.benchId != null && !s.benchId.isBlank()) {
            s.mode = BankerSession.Mode.BANK;
        }
    }

    public void clear(UUID playerId) {
        sessions.remove(playerId);
    }
}

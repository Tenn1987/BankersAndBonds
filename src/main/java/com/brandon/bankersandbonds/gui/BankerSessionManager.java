package com.brandon.bankersandbonds.gui;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class BankerSessionManager {
    private final Map<UUID, BankerSession> sessions = new ConcurrentHashMap<>();

    public BankerSession getOrCreate(UUID playerId, String defaultFrom, String defaultTo) {
        return sessions.computeIfAbsent(playerId, id -> new BankerSession(defaultFrom, defaultTo, 50));
    }

    public void clear(UUID playerId) {
        sessions.remove(playerId);
    }
}
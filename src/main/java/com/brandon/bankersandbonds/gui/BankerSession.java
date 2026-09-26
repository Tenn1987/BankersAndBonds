package com.brandon.bankersandbonds.gui;

import java.util.UUID;

public final class BankerSession {

    /** What tab the player is currently using */
    public enum Mode {
        EXCHANGE, // moneychanger tab
        BANK      // bank tab
    }

    // Moneychanger state
    public String fromCode;
    public String toCode;
    public String bankCode;
    public long amount;

    // Bank bench context (set when opening a bench)
    public String benchId;         // stored on lectern PDC
    public UUID benchOwnerUuid;    // first claimant / owner

    public Mode mode = Mode.EXCHANGE;

    public BankerSession(String fromCode, String toCode, long amount) {
        this.fromCode = fromCode;
        this.toCode = toCode;
        this.amount = amount;
    }
}

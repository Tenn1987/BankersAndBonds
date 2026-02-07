package com.brandon.bankersandbonds.gui;

public final class BankerSession {
    public String fromCode;
    public String toCode;
    public long amount;

    public BankerSession(String fromCode, String toCode, long amount) {
        this.fromCode = fromCode;
        this.toCode = toCode;
        this.amount = amount;
    }
}
package com.reality.common.creator.building.cache;

/** A token bucket using monotonic time. Thread safe: reject requests BEFORE queuing server work. */
public final class BuildingCacheBudget {
    private final double rate,capacity;
    private double tokens;private long last;
    public BuildingCacheBudget(double perSecond,double capacity,long now){if(perSecond<=0||capacity<=0)throw new IllegalArgumentException();rate=perSecond;this.capacity=capacity;tokens=capacity;last=now;}
    public boolean take(double amount,long now){return takeLeaving(amount,0,now);}
    /** Optional data may spend only tokens left above a regular structural frame's allowance. */
    public synchronized boolean takeLeaving(double amount,double reserve,long now){
        if(amount<0||reserve<0||amount+reserve>capacity)return false;
        long elapsed=Math.max(0,now-last);last=Math.max(last,now);tokens=Math.min(capacity,tokens+elapsed/1_000_000_000d*rate);
        if(tokens<amount+reserve)return false;
        tokens-=amount;return true;
    }
}

package com.reality.core.creator.player;

import com.reality.core.creator.trigger.CanvasInputKeys;

import java.util.HashSet;
import java.util.Set;

/** Bounded edges, independent of OS repeat and per-tick holding. Reset never emits release. */
public final class PlayerInputEdges {
    private final Set<Integer> down=new HashSet<>();
    private long window=Long.MIN_VALUE;
    private int requests;
    public boolean allow(long now){
        if(window==Long.MIN_VALUE||now<window||now-window>=20){window=now;requests=0;}
        if(++requests<=40)return true;
        clear();requests=41;return false;
    }
    public boolean edge(int key,boolean pressed){return CanvasInputKeys.valid(key)&&(pressed?down.add(key):down.remove(key));}
    public void clear(){down.clear();}
}

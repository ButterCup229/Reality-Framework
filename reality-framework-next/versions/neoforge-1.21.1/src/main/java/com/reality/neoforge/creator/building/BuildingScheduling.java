package com.reality.neoforge.creator.building;

import net.minecraft.server.level.ServerPlayer;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** One coalescing network mailbox per connected viewer; first preference is immediate,
 * later changes are consumed at most once/second.
 * Player identity is rechecked before use, so a previous connection cannot steer a new one. */
public final class BuildingScheduling {
    private record Preference(ServerPlayer player,BuildingUpdateOrder order){}
    private static final Map<UUID,Preference> mailbox=new ConcurrentHashMap<>();
    private BuildingScheduling(){}
    public static void offer(ServerPlayer player,BuildingUpdateOrder order){
        if(player.connection!=null&&player.connection.isAcceptingMessages())mailbox.put(player.getUUID(),new Preference(player,order));
    }
    static BuildingUpdateOrder poll(ServerPlayer player){
        var value=mailbox.remove(player.getUUID());return value!=null&&value.player==player?value.order:null;
    }
    static void remove(UUID player){mailbox.remove(player);}
    static void clear(){mailbox.clear();}
}

package com.reality.neoforge.creator.player;

import com.reality.core.creator.player.CanvasPlayerBehavior.Action;
import net.minecraft.nbt.CompoundTag;
import java.util.*;

/** Only resolved permissions, not private target values or predicates, enter entity metadata. */
public final class PlayerBehaviorPolicy {
    public static final PlayerBehaviorPolicy OPEN=new PlayerBehaviorPolicy(0,Map.of(),Map.of());
    private final int defaults,restricted;
    private final Map<String,Integer> ids;
    private final Map<UUID,Integer> players;
    public PlayerBehaviorPolicy(int defaults,Map<String,Integer> ids,Map<UUID,Integer> players){
        if(ids.size()>4096||players.size()>4096)throw new IllegalArgumentException("目标操作同步超过安全容量");
        this.defaults=defaults;this.ids=Map.copyOf(ids);this.players=Map.copyOf(players);
        int mask=defaults;for(int value:ids.values())mask|=value;for(int value:players.values())mask|=value;restricted=mask;
    }
    public static int bit(Action action){return 1<<action.ordinal();}
    public boolean filtered(Action action){return (restricted&bit(action))!=0;}
    public boolean allows(Action action,String id,UUID target){return ((target==null?ids.getOrDefault(id,defaults):players.getOrDefault(target,ids.getOrDefault(id,defaults)))&bit(action))==0;}
    public CompoundTag toTag(){
        var tag=new CompoundTag();tag.putInt("default",defaults);var types=new CompoundTag();ids.forEach(types::putInt);tag.put("ids",types);
        var targets=new CompoundTag();players.forEach((id,mask)->targets.putInt(id.toString(),mask));tag.put("players",targets);return tag;
    }
    public static PlayerBehaviorPolicy fromTag(CompoundTag tag){
        if(tag.isEmpty())return OPEN;
        var types=tag.getCompound("ids");var targets=tag.getCompound("players");
        if(types.size()>4096||targets.size()>4096)throw new IllegalArgumentException("Invalid contact metadata capacity");
        var ids=new HashMap<String,Integer>();for(String id:types.getAllKeys())ids.put(id,types.getInt(id));
        var players=new HashMap<UUID,Integer>();for(String id:targets.getAllKeys())players.put(UUID.fromString(id),targets.getInt(id));
        return new PlayerBehaviorPolicy(tag.getInt("default"),ids,players);
    }
}

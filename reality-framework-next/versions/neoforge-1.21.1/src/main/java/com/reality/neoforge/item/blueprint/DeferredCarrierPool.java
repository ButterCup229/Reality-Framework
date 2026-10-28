package com.reality.neoforge.item.blueprint;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.function.BiConsumer;

/** Loaded native item carriers, not a world inventory scanner. Server thread only. */
final class DeferredCarrierPool {
    // Native runtime IDs distinguish even two loaded carriers with the same persistent UUID.
    private final Map<Integer,WeakReference<Entity>> ground=new HashMap<>(),payloads=new HashMap<>();
    private MinecraftServer server;
    private boolean seeded;
    private long worldScans,worldVisits,carrierVisits;

    void start(MinecraftServer current){clear();server=Objects.requireNonNull(current);}
    void clear(){ground.clear();payloads.clear();server=null;seeded=false;worldScans=worldVisits=carrierVisits=0;}
    private boolean belongs(Entity entity){return server!=null&&server.isSameThread()&&entity.level() instanceof ServerLevel level&&level.getServer()==server;}
    private static boolean supported(Entity entity){return entity instanceof ItemEntity||entity instanceof ThrownPotion||entity instanceof AreaEffectCloud;}
    void joined(Entity entity){if(belongs(entity)&&supported(entity)&&!entity.isRemoved())(entity instanceof ItemEntity?ground:payloads).put(entity.getId(),new WeakReference<>(entity));}
    void left(Entity entity){var loaded=entity instanceof ItemEntity?ground:payloads;var old=loaded.get(entity.getId());if(old!=null&&old.get()==entity)loaded.remove(entity.getId());}
    List<ItemEntity> items(){
        var items=new ArrayList<ItemEntity>();
        for(var iterator=ground.entrySet().iterator();iterator.hasNext();){var entity=iterator.next().getValue().get();
            if(entity==null||entity.isRemoved()){iterator.remove();continue;}
            if(entity instanceof ItemEntity item&&belongs(item)&&((ServerLevel)item.level()).getEntity(item.getId())==item)items.add(item);
        }
        return List.copyOf(items);
    }

    void discover(Set<UUID> wanted,BiConsumer<ItemStack,Entity> found){
        if(server==null||!server.isSameThread()||wanted.isEmpty())return;
        if(!seeded){
            // Lazy once per runtime start. Entity joins maintain the pool thereafter; a new
            // accepted identity never repeats the scan of unrelated mobs/vehicles/players.
            worldScans++;
            for(var level:server.getAllLevels())for(var entity:level.getAllEntities()){worldVisits++;joined(entity);}
            seeded=true;
        }
        // Ground stacks (including nested containers) are validated together by the bounded
        // source snapshot when a wait actually needs its source. Acceptance need not read them.
        for(var entry:List.copyOf(payloads.entrySet())){
            var entity=entry.getValue().get();
            if(entity==null||entity.isRemoved()){payloads.remove(entry.getKey(),entry.getValue());continue;}
            if(!belongs(entity)||((ServerLevel)entity.level()).getEntity(entity.getId())!=entity)continue;
            carrierVisits++;
            // Read live stacks rather than caching payload UUIDs. A native/mod stack change
            // on an existing carrier must be visible to the next accepted identity.
            var stack=BlueprintPotionRuntime.payloadStack(entity);
            var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
            if(!stack.isEmpty()&&data.hasUUID("reality:holder_id")&&wanted.contains(data.getUUID("reality:holder_id")))found.accept(stack,entity);
        }
    }
    long worldScans(){return worldScans;}
    long worldVisits(){return worldVisits;}
    long carrierVisits(){return carrierVisits;}
}

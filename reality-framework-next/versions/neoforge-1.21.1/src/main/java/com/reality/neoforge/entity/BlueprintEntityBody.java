package com.reality.neoforge.entity;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.neoforge.RealityMod;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.*;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import java.util.*;

/** Shared native collision dimensions, deliberately independent of observer appearance and speed. */
@EventBusSubscriber(modid=RealityMod.MOD_ID)
public final class BlueprintEntityBody {
    // Entity.equals/hashCode use the numeric network id, so an integrated server's entity
    // compares equal to its client copy. Keep sides separate or the server's cached body
    // suppresses the client's first refresh (and a client removal can erase server state).
    // Weak keys cover unloaded entities; values never retain their entity or world.
    private static final Map<LivingEntity,EntityBlueprint.SharedBody> SERVER_BODIES=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<LivingEntity,EntityBlueprint.SharedBody> CLIENT_BODIES=Collections.synchronizedMap(new WeakHashMap<>());
    private static Map<LivingEntity,EntityBlueprint.SharedBody> bodies(LivingEntity entity){return entity.level().isClientSide()?CLIENT_BODIES:SERVER_BODIES;}
    public static void apply(LivingEntity entity,EntityBlueprint.SharedBody body){
        if(entity instanceof Player)return;
        var next=body==null||!body.custom()?null:body;
        var cache=bodies(entity);var before=next==null?cache.remove(entity):cache.put(entity,next);
        if(!Objects.equals(before,next))entity.refreshDimensions();
    }
    public static void sync(LivingEntity entity){
        if(entity.level().isClientSide()||entity instanceof Player)return;
        var definition=BlueprintEntityRuntime.definition(entity);
        apply(entity,definition==null?null:definition.sharedBody());
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void size(EntityEvent.Size event){
        if(!(event.getEntity() instanceof LivingEntity living))return;
        var body=bodies(living).get(living);if(body==null)return;
        event.setNewSize(resize(event.getNewSize(),body));
    }
    static EntityDimensions resize(EntityDimensions original,EntityBlueprint.SharedBody body){
        float width=(float)body.width(),height=(float)body.height();
        var fallback=EntityDimensions.scalable(width,height);
        // Marker armor stands legitimately start at 0 x 0. A ratio from zero, NaN,
        // infinity or an unrepresentably small source has no physical meaning.
        if(!Float.isFinite(original.width())||!Float.isFinite(original.height())||original.width()<=0||original.height()<=0)
            return new EntityDimensions(width,height,fallback.eyeHeight(),fallback.attachments(),original.fixed());
        float x=(float)((double)width/original.width()),y=(float)((double)height/original.height());
        if(!Float.isFinite(x)||!Float.isFinite(y)||x<=0||y<=0)
            return new EntityDimensions(width,height,fallback.eyeHeight(),fallback.attachments(),original.fixed());
        float eye=(float)((double)original.eyeHeight()*y);
        if(!Float.isFinite(eye)||eye<0)eye=fallback.eyeHeight();
        // Preserve valid native proportions; no movement attribute or velocity writes.
        return new EntityDimensions(width,height,eye,original.attachments().scale(x,y,x),original.fixed());
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void joined(EntityJoinLevelEvent event){
        if(!event.getLevel().isClientSide()&&event.getEntity() instanceof LivingEntity living)sync(living);
    }
    @SubscribeEvent public static void tick(EntityTickEvent.Pre event){
        if(event.getEntity() instanceof LivingEntity living&&!living.level().isClientSide()&&!(living instanceof Player)
                &&(SERVER_BODIES.containsKey(living)||BlueprintEntityRuntime.hasBlueprintReference(living)))sync(living);
    }
    @SubscribeEvent public static void left(EntityLeaveLevelEvent event){
        if(event.getEntity() instanceof LivingEntity living)bodies(living).remove(living);
    }
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event){
        SERVER_BODIES.clear();
    }
    private BlueprintEntityBody(){}
}

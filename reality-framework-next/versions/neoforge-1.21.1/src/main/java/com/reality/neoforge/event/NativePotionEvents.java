package com.reality.neoforge.event;

import com.reality.core.event.EventType;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.ThrownPotion;
import java.util.*;

/** Collect native deliveries, not nearby candidates. One input per delivered-to target,
 * after all native effects finish. Custom blueprint payloads already own their event path. */
public final class NativePotionEvents {
    public static Batch begin(Entity source,EventType type){
        if(source.level().isClientSide()||source.getPersistentData().contains("reality:canvas_potion")||!ExternalRuleService.listensTo(type))return null;
        // ServerLevel increments entity age before calling tick(), not inside it.
        if(source instanceof AreaEffectCloud cloud&&(cloud.tickCount%5!=0||cloud.tickCount<cloud.getWaitTime()))return null;
        Entity owner=source instanceof ThrownPotion potion?potion.getOwner():source instanceof AreaEffectCloud cloud?cloud.getOwner():null;
        return owner instanceof ServerPlayer player?new Batch(player,type,"native-potion:"+source.getStringUUID()+":"+source.tickCount):null;
    }
    public static final class Batch {
        private final ServerPlayer actor;
        private final EventType type;
        private final String key;
        private final Set<UUID> targets=new LinkedHashSet<>();
        private Batch(ServerPlayer actor,EventType type,String key){this.actor=actor;this.type=type;this.key=key;}
        public void capture(LivingEntity target){targets.add(target.getUUID());}
        public void flush(){for(var target:targets)ExternalRuleService.nativePlayerEvent(type,actor,key+":"+target);}
    }
    private NativePotionEvents(){}
}

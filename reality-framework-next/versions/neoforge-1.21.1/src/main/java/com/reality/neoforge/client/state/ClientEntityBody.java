package com.reality.neoforge.client.state;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.BlueprintEntityBody;
import com.reality.neoforge.network.entity.ClientboundEntityProjectionPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.*;
import java.lang.ref.WeakReference;
import java.util.*;

/** Physical dimensions outlive visual-cache eviction, but not tracking/world lifecycles. */
@EventBusSubscriber(modid=RealityMod.MOD_ID,value=Dist.CLIENT)
public final class ClientEntityBody {
    private static final Map<UUID,WeakReference<LivingEntity>> TRACKED=new HashMap<>();
    @SubscribeEvent public static void joined(EntityJoinLevelEvent event){
        if(!event.getLevel().isClientSide()||!(event.getEntity() instanceof LivingEntity living)||living instanceof Player)return;
        TRACKED.put(living.getUUID(),new WeakReference<>(living));
        var view=ClientEntityProjectionCache.get(living);if(view!=null)BlueprintEntityBody.apply(living,view.sharedBody());
    }
    @SubscribeEvent public static void left(EntityLeaveLevelEvent event){
        if(!event.getLevel().isClientSide()||!(event.getEntity() instanceof LivingEntity living))return;
        var ref=TRACKED.get(living.getUUID());if(ref!=null&&ref.get()==living)TRACKED.remove(living.getUUID());
    }
    public static void accept(ClientboundEntityProjectionPayload packet){
        var ref=TRACKED.get(packet.entityId());var entity=ref==null?null:ref.get();
        if(entity!=null&&entity.level()==Minecraft.getInstance().level)BlueprintEntityBody.apply(entity,packet.removed()?null:packet.sharedBody());
    }
    public static void remove(UUID id){var ref=TRACKED.get(id);var entity=ref==null?null:ref.get();if(entity!=null)BlueprintEntityBody.apply(entity,null);}
    public static void clear(){for(var ref:TRACKED.values()){var entity=ref.get();if(entity!=null)BlueprintEntityBody.apply(entity,null);}TRACKED.clear();}
    private ClientEntityBody(){}
}

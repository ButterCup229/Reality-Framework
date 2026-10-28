package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.core.creator.trigger.CanvasBudgetDisplay;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.BlueprintEntityEvents;
import com.reality.neoforge.item.blueprint.*;
import com.reality.neoforge.network.creator.BudgetDisplaysPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Explicit author opt-in. Reads only own hands, one reachable pointed target, and rule displays.
 * No remote selection packet, world scan, inventory initialization or private clock broadcast. */
@EventBusSubscriber(modid="reality")
public final class PlayerBudgetDisplays {
    private static final Map<UUID,BudgetDisplaysPayload> sent=new HashMap<>();
    private static final Map<UUID,Long> warned=new HashMap<>();
    private static final Set<UUID> subscribed=new HashSet<>();
    private static long updates;
    private PlayerBudgetDisplays(){}
    public static long updates(){return updates;}
    public static void subscribe(ServerPlayer player,boolean enabled){if(enabled)subscribed.add(player.getUUID());else{subscribed.remove(player.getUUID());sent.remove(player.getUUID());}}
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event){if(event.getEntity() instanceof ServerPlayer player&&player.tickCount%5==0&&subscribed.contains(player.getUUID()))refresh(player);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){subscribed.remove(event.getEntity().getUUID());sent.remove(event.getEntity().getUUID());warned.remove(event.getEntity().getUUID());}
    @SubscribeEvent public static void stop(net.neoforged.neoforge.event.server.ServerStoppedEvent event){subscribed.clear();sent.clear();warned.clear();updates=0;}
    public static void refresh(ServerPlayer player){
        var next=snapshot(player);var old=sent.get(player.getUUID());
        if(next.equals(old))return;
        if(old!=null||!next.entries().isEmpty()||next.omitted()>0){PacketDistributor.sendToPlayer(player,next);updates++;}
        sent.put(player.getUUID(),next);
    }
    /** Testable production path: reading cannot cause creation, payment or effects. */
    public static BudgetDisplaysPayload snapshot(ServerPlayer player){
        var output=new LinkedHashMap<CanvasBudgetDisplay.Key,CanvasBudgetDisplay>();
        if(player.isAlive()&&!player.isSpectator()){
            collect(player,output,()->BlueprintItemTimeBudgets.displays(player.getMainHandItem(),player,"主手"));
            collect(player,output,()->BlueprintItemTimeBudgets.displays(player.getOffhandItem(),player,"副手"));
            if(BlueprintBlockRuntime.hasBudgetDisplays()||BlueprintEntityEvents.hasBudgetDisplays())collect(player,output,()->pointed(player));
            collect(player,output,()->ExternalRuleService.budgetDisplays(player));
        }
        var values=new ArrayList<>(output.values());int omitted=Math.max(0,values.size()-CanvasBudgetDisplay.MAX_ENTRIES);
        return new BudgetDisplaysPayload(player.level().dimension().location().toString(),values.subList(0,Math.min(values.size(),CanvasBudgetDisplay.MAX_ENTRIES)),omitted);
    }
    private static void collect(ServerPlayer player,Map<CanvasBudgetDisplay.Key,CanvasBudgetDisplay> output,java.util.function.Supplier<List<CanvasBudgetDisplay>> source){
        try{for(var row:source.get())output.putIfAbsent(row.key(),row);}
        catch(RuntimeException error){long now=player.level().getGameTime();if(now>=warned.getOrDefault(player.getUUID(),Long.MIN_VALUE)){warned.put(player.getUUID(),now+200);RealityMod.LOGGER.warn("Budget display withheld; source data unchanged",error);}}
    }
    private static List<CanvasBudgetDisplay> pointed(ServerPlayer player){
        var level=player.serverLevel();var start=player.getEyePosition();
        // Presentation-only safety cap; does not clamp authored variables, attacks or reach.
        double blockRange=Math.min(16,player.blockInteractionRange()),entityRange=Math.min(16,player.entityInteractionRange());
        double range=Math.max(blockRange,entityRange);if(!Double.isFinite(range)||range<=0)return List.of();
        var direction=player.getViewVector(1);var end=start.add(direction.scale(range));int steps=(int)Math.ceil(range);
        for(int i=0;i<=steps;i++)if(!level.hasChunkAt(BlockPos.containing(start.lerp(end,i/(double)steps))))return List.of();
        var blockHit=level.clip(new ClipContext(start,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        double nearest=blockHit.getType()==HitResult.Type.MISS?range*range:start.distanceToSqr(blockHit.getLocation());
        LivingEntity selected=null;
        for(var candidate:level.getEntities(player,player.getBoundingBox().expandTowards(direction.scale(range)).inflate(1),
                e->e instanceof LivingEntity&&e.isAlive()&&!e.isSpectator()&&e.isPickable())){
            var hit=candidate.getBoundingBox().inflate(candidate.getPickRadius()).clip(start,end);if(hit.isEmpty())continue;
            double distance=start.distanceToSqr(hit.get());
            if(distance<nearest&&distance<=entityRange*entityRange){nearest=distance;selected=(LivingEntity)candidate;}
        }
        if(selected!=null)return BlueprintEntityEvents.budgetDisplays(selected,player);
        if(blockHit.getType()!=HitResult.Type.MISS&&nearest<=blockRange*blockRange&&level.hasChunkAt(blockHit.getBlockPos())
                &&level.getBlockEntity(blockHit.getBlockPos()) instanceof BlueprintBlockEntity block)return BlueprintBlockRuntime.budgetDisplays(block,player);
        return List.of();
    }
}

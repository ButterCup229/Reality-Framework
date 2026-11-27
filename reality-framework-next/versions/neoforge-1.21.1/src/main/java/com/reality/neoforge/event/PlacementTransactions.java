package com.reality.neoforge.event;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.event.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.event.level.BlockEvent;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** EntityPlaceEvent is cancellable, not a completion event. Settle only after NeoForge returns
 * from snapshot protection and restores the final world/stack. No tasks survive the call. */
public final class PlacementTransactions {
    private PlacementTransactions() {}
    private record NativePlace(BlockEvent.EntityPlaceEvent event,Consumer<EventContext> dispatch) {}
    private record BlueprintPlace(BlueprintBlockEntity block,UUID owner) {}
    private static final class Frame {
        final UseOnContext use;
        final ItemStack stack,before;
        final Map<BlockPos,NativePlace> places=new LinkedHashMap<>();
        BlueprintPlace blueprint;
        Frame(UseOnContext use){this.use=use;stack=use.getItemInHand();before=stack.copy();}
    }
    private static final ThreadLocal<ArrayDeque<Frame>> ACTIVE=ThreadLocal.withInitial(ArrayDeque::new);
    private static final java.util.concurrent.atomic.AtomicLong IDS=new java.util.concurrent.atomic.AtomicLong();

    public static InteractionResult use(UseOnContext use,Supplier<InteractionResult> original){
        if(use.getLevel().isClientSide()||!(use.getPlayer() instanceof ServerPlayer))return original.get();
        var frame=new Frame(use);var frames=ACTIVE.get();frames.push(frame);InteractionResult result;
        try{result=original.get();}finally{frames.pop();if(frames.isEmpty())ACTIVE.remove();}
        if(result.consumesAction())finish(frame);
        return result;
    }
    public static void capture(BlockEvent.EntityPlaceEvent event,Consumer<EventContext> dispatch){
        var frames=ACTIVE.get();if(frames.isEmpty()){ACTIVE.remove();return;}
        var frame=frames.peek();if(event.getEntity()!=frame.use.getPlayer()||event.getLevel()!=frame.use.getLevel())return;
        frame.places.putIfAbsent(event.getPos().immutable(),new NativePlace(event,dispatch));
    }
    public static void blueprint(UseOnContext use,BlueprintBlockEntity block,ItemBlueprint definition,UUID owner){
        var frames=ACTIVE.get();if(frames.isEmpty()){ACTIVE.remove();return;}var frame=frames.peek();
        if(frame.use!=use)return;
        frame.blueprint=new BlueprintPlace(block,owner);
    }
    private static void finish(Frame frame){
        var level=frame.use.getLevel();var player=(ServerPlayer)frame.use.getPlayer();var bridge=RealityMod.getInstance().getHolderBridge();long transaction=IDS.incrementAndGet();
        for(var entry:frame.places.entrySet()){
            var event=entry.getValue().event();var pos=entry.getKey();
            if(event.isCanceled()||!level.getBlockState(pos).equals(event.getPlacedBlock()))continue;
            var authored=frame.blueprint;
            if(authored!=null&&(authored.block().isRemoved()||level.getBlockEntity(pos)!=authored.block()))continue;
            if(authored==null)com.reality.neoforge.peek.NativePeekWindows.placed(player,pos,event.getPlacedBlock(),frame.before);
            if(authored!=null){
                level.gameEvent(player,net.minecraft.world.level.gameevent.GameEvent.BLOCK_PLACE,pos);
                level.playSound(null,pos,net.minecraft.sounds.SoundEvents.STONE_PLACE,net.minecraft.sounds.SoundSource.BLOCKS,1,1);
            }
            // A consumed item has no surviving holder. Keep its captured values for this one
            // completion; never redirect self writes into the next stack in the player's hand.
            var effectStack=frame.stack.isEmpty()?frame.before:frame.stack;
            boolean consumed=frame.stack.isEmpty();
            var inputs=new BlueprintContext(effectStack,level,player)
                .withPosition("target",new com.reality.core.creator.trigger.CanvasRegion.Position(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,level.dimension().location().toString()))
                .withCompletedAction(consumed,()->frame.stack.isEmpty()==consumed);
            var context=EventContext.builder(EventType.ON_PLACE_COMPLETE,BuiltInRegistries.BLOCK.getKey(event.getPlacedBlock().getBlock()).toString())
                .withAttribute("studio_item_consumed",frame.stack.isEmpty())
                .withObserver(bridge.ofPlayer(player)).withExecutor(bridge.ofPlayer(player)).withWorld(bridge.ofLevel(level))
                .withHeldItem(bridge.ofItemStack(effectStack)).withGameTime(level.getGameTime())
                .withDeduplicationKey("placed:"+transaction+":"+pos.asLong());
            context.withAttribute("studio_inputs",inputs);
            if(authored!=null)context.withAttribute("studio_item_state",authored.owner().toString());
            try{entry.getValue().dispatch().accept(context.build());if(frame.stack.isEmpty())BlueprintDeferredRuntime.destroyed(frame.before);}
            catch(RuntimeException error){RealityMod.LOGGER.error("Committed placement effect failed at {} (world placement retained)",pos,error);}
        }
    }
}

package com.reality.neoforge.event;

import com.reality.core.event.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.level.BlockEvent;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** A BreakEvent is only a permission request. The native removeBlock result is the commit point. */
public final class BlockBreakTransactions {
    private BlockBreakTransactions() {}
    private static final class Frame {
        final ServerPlayer player;
        final BlockPos position;
        final ItemStack tool,before;
        final BlueprintContext inputs;
        final String owner;
        final Runnable blockEffects;
        BlockEvent.BreakEvent event;
        Consumer<EventContext> dispatch;
        boolean removed;
        Frame(ServerPlayer player,BlockPos position){
            this.player=player;this.position=position.immutable();tool=player.getMainHandItem();before=tool.copy();
            inputs=new BlueprintContext(before,player.level(),player).withPosition("target",new com.reality.core.creator.trigger.CanvasRegion.Position(position.getX()+.5,position.getY()+.5,position.getZ()+.5,player.level().dimension().location().toString()));
            owner=inputs.eventState();
            Runnable pending=()->{};
            if(player.level().getBlockEntity(position) instanceof com.reality.neoforge.item.blueprint.BlueprintBlockEntity block)try{pending=com.reality.neoforge.item.blueprint.BlueprintBlockRuntime.prepareBreak(block,player);}catch(RuntimeException error){RealityMod.LOGGER.warn("方块挖掘流程准备失败，不修改挖掘结果：{}",error.getMessage());}
            blockEffects=pending;
        }
    }
    private static final ThreadLocal<ArrayDeque<Frame>> ACTIVE=ThreadLocal.withInitial(ArrayDeque::new);
    private static final java.util.concurrent.atomic.AtomicLong IDS=new java.util.concurrent.atomic.AtomicLong();
    public static boolean destroy(ServerPlayer player,BlockPos position,BooleanSupplier original){
        var frame=new Frame(player,position);var frames=ACTIVE.get();frames.push(frame);boolean result;
        try{result=original.getAsBoolean();}finally{frames.pop();if(frames.isEmpty())ACTIVE.remove();}
        if(result&&frame.removed&&frame.event!=null&&!frame.event.isCanceled()&&!frame.event.getState().isAir()){
            try{frame.blockEffects.run();}catch(RuntimeException error){RealityMod.LOGGER.error("方块已挖除，方块事件结算失败，不重新执行",error);}
            var bridge=RealityMod.getInstance().getHolderBridge();var effectStack=frame.tool.isEmpty()?frame.before:frame.tool;
            boolean consumed=frame.tool.isEmpty();
            var inputs=new BlueprintContext(effectStack,player.level(),player)
                .withPosition("target",new com.reality.core.creator.trigger.CanvasRegion.Position(position.getX()+.5,position.getY()+.5,position.getZ()+.5,player.level().dimension().location().toString()))
                .withCompletedAction(consumed,()->frame.tool.isEmpty()==consumed);
            var context=EventContext.builder(EventType.ON_BREAK_COMPLETE,BuiltInRegistries.BLOCK.getKey(frame.event.getState().getBlock()).toString())
                .withExecutor(bridge.ofPlayer(player)).withObserver(bridge.ofPlayer(player)).withWorld(bridge.ofLevel(player.level()))
                .withHeldItem(bridge.ofItemStack(effectStack)).withGameTime(player.level().getGameTime())
                .withAttribute("studio_inputs",inputs).withAttribute("studio_item_consumed",consumed)
                .withDeduplicationKey("broken:"+IDS.incrementAndGet()+":"+position.asLong());
            if(frame.owner!=null)context.withAttribute("studio_item_state",frame.owner);
            try{frame.dispatch.accept(context.build());if(consumed)com.reality.neoforge.item.blueprint.BlueprintDeferredRuntime.destroyed(frame.before);}
            catch(RuntimeException error){RealityMod.LOGGER.error("Committed break effect failed at {} (world change retained)",position,error);}
        }
        return result;
    }
    public static void capture(BlockEvent.BreakEvent event,Consumer<EventContext> dispatch){
        var frames=ACTIVE.get();if(frames.isEmpty()){ACTIVE.remove();return;}var frame=frames.peek();
        if(frame.player==event.getPlayer()&&frame.position.equals(event.getPos())){frame.event=event;frame.dispatch=dispatch;}
    }
    public static void removed(BlockPos position,boolean removed){
        var frames=ACTIVE.get();if(frames.isEmpty()){ACTIVE.remove();return;}var frame=frames.peek();
        if(frame.position.equals(position)&&removed)frame.removed=true;
    }
}

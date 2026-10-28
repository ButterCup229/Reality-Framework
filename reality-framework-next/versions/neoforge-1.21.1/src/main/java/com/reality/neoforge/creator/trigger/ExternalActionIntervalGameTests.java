package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalEntityEventGameTests;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.*;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** A single short real-route check for new stateless action gates, not a full replay. */
@GameTestHolder("reality_action_interval_qa") @PrefixGameTestTemplate(false)
public final class ExternalActionIntervalGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static void interval(JsonObject doc,String id){ExternalEntityEventGameTests.node(doc,id).add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"interval\",\"unit\":\"tick\",\"ticks\":20,\"exit\":\"cancel\"}}"));}
    @GameTest(template="empty",batch="action_interval",timeoutTicks=90)
    public static void native_item_block_and_entity_actions_gate_before_snapshots_and_never_replay(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("action-interval-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var pos=h.absolutePos(new BlockPos(2,2,2));var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);pig.discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var blockDoc=ExternalTimingIntegrationGameTests.blockDocument();interval(blockDoc,"use");ExternalContentDelivery.give(a,blockDoc,"timing-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"native block placed");check(level.getBlockEntity(pos) instanceof BlueprintBlockEntity,"real physical block");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            var entityDoc=ExternalEntityEventGameTests.document();ExternalEntityEventGameTests.event(entityDoc,"use","interact","{\"mode\":\"user\"}","target","entityevent:player",1);ExternalEntityEventGameTests.output(entityDoc,"use","world","world","entityevent:world",1);interval(entityDoc,"use");ExternalContentDelivery.give(a,entityDoc,"entity-events");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(entityDoc,"entity-events").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"real entity");
            var itemDoc=ExternalItemBudgetGameTests.document("player");interval(itemDoc,"t");ExternalContentDelivery.give(a,itemDoc,"item-budget-player");var stack=a.getMainHandItem();var bridge=mod.getHolderBridge();var world=bridge.ofLevel(level);var itemWorld=VariableId.parse("itembudgetqa:world");var blockWorld=VariableId.parse("timingqa:world");var entityWorld=VariableId.parse("entityevent:world");var personal=VariableId.parse("entityevent:player");
            for(var v:List.of(itemWorld,blockWorld,entityWorld))world.set(v,0);for(var p:List.of(a,b)){bridge.ofPlayer(p).set(personal,0);bridge.ofPlayer(p).set(VariableId.parse("itembudgetqa:score"),0);}
            var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
            Runnable actions=()->{a.setItemInHand(InteractionHand.MAIN_HAND,stack);stack.use(level,a,InteractionHand.MAIN_HAND);a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);level.getBlockState(pos).useWithoutItem(level,a,hit);a.interactOn(pig,InteractionHand.MAIN_HAND);b.interactOn(pig,InteractionHand.MAIN_HAND);a.setItemInHand(InteractionHand.MAIN_HAND,stack);};
            int next=40-(int)Math.floorMod(level.getGameTime(),20L);
            h.runAfterDelay(next-1,()->{try{
                long blockReads=BlueprintBlockRuntime.captures(),entityReads=BlueprintEntityEvents.captures();actions.run();check(world.get(itemWorld)==0&&world.get(blockWorld)==0&&world.get(entityWorld)==0,"off-point actions do not execute");check(BlueprintBlockRuntime.captures()==blockReads&&BlueprintEntityEvents.captures()==entityReads,"rejected physical actions do not snapshot audiences");check(BlueprintDeferredRuntime.rows().isEmpty(),"no deferred click");CreatorWorkbenchService.start(server,workspace);
            }catch(Throwable error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(next,()->{try{check(level.getGameTime()%20==0,"actual cumulative clock point");check(world.get(itemWorld)==0&&world.get(blockWorld)==0&&world.get(entityWorld)==0&&BlueprintDeferredRuntime.rows().isEmpty(),"reloading or reaching the point does not replay an earlier click");}catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(next+20,()->{try{
                actions.run();check(world.get(itemWorld)==1,"real item use at the point");check(world.get(blockWorld)==2,"range branch executes once per selected recipient");check(world.get(entityWorld)==2&&bridge.ofPlayer(a).get(personal)==1&&bridge.ofPlayer(b).get(personal)==1,"two actual entity users retain independent outputs");check(BlueprintDeferredRuntime.rows().isEmpty(),"no new waiting queue");
            }catch(Throwable error){cleanup.run();throw error;}});
            h.runAfterDelay(next+21,()->{try{
                actions.run();check(world.get(itemWorld)==1&&world.get(blockWorld)==2&&world.get(entityWorld)==2,"subsequent off-point actions still rejected");RealityMod.LOGGER.info("ACTION_INTERVAL_NATIVE_PASS native item use, real placed block range recipients, native entity A/B interactions, zero rejected-audience snapshots, reload and no clock replay");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

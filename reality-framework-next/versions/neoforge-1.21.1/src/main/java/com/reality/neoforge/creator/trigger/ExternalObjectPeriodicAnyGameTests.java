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

/** New ANY clocks only: no old container or full regression suite. */
@GameTestHolder("reality_object_periodic_any_qa") @PrefixGameTestTemplate(false)
public final class ExternalObjectPeriodicAnyGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static void configure(JsonObject doc,boolean block){
        var t=ExternalEntityEventGameTests.node(doc,"use");t.addProperty("event",block?"interact":"tick");t.add("events",JsonParser.parseString(block?"[\"interact\",\"tick\"]":"[\"tick\",\"interact\"]"));t.addProperty("eventMode","any");t.addProperty("ticks",20);
        t.add("mounts",JsonParser.parseString("{\"window\":{\"enabled\":true,\"startTick\":0,\"endTick\":2000},\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}}"));
    }
    @GameTest(template="empty",batch="object_periodic_any",timeoutTicks=90)
    public static void native_actions_and_local_clocks_keep_delayed_recipients_across_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("object-periodic-any-"+UUID.randomUUID());long oldDay=level.getDayTime();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var pos=h.absolutePos(new BlockPos(2,2,2));var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);pig.discard();leave.run();a.discard();b.discard();level.setDayTime(oldDay);CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,workspace);level.setDayTime(1000);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var bd=ExternalTimingIntegrationGameTests.blockDocument();configure(bd,true);ExternalContentDelivery.give(a,bd,"timing-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"native placement");var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"physical block");
            var ed=ExternalEntityEventGameTests.document();ExternalEntityEventGameTests.event(ed,"use","tick","{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":5}}","target","entityevent:player",1);ExternalEntityEventGameTests.output(ed,"use","world","world","entityevent:world",1);configure(ed,false);ExternalContentDelivery.give(a,ed,"entity-events");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(ed,"entity-events").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"native entity");
            var world=mod.getHolderBridge().ofLevel(level);var bw=VariableId.parse("timingqa:world");var ew=VariableId.parse("entityevent:world");var personal=VariableId.parse("entityevent:player");world.set(bw,0);world.set(ew,0);for(var p:List.of(a,b))mod.getHolderBridge().ofPlayer(p).set(personal,0);
            level.getBlockState(pos).useWithoutItem(level,a,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));a.interactOn(pig,InteractionHand.MAIN_HAND);
            check(BlueprintDeferredRuntime.rows().size()==4,"two actual inputs each select two recipients");check(BlueprintDeferredRuntime.rows().stream().allMatch(t->a.getUUID().equals(t.actor())&&t.participant()!=null&&a.getUUID().equals(t.participant().player())),"actual action retains original actor and participant");check(world.get(bw)==0&&world.get(ew)==0,"explicit delay does not execute immediately");
            h.runAfterDelay(5,()->{check(world.get(bw)==2&&world.get(ew)==2,"both native actions finish once per original recipient");check(BlueprintDeferredRuntime.rows().isEmpty(),"finished waits removed");});
            h.runAfterDelay(8,()->{try{var saved=block.saveWithFullMetadata(level.registryAccess());BlueprintBlockRuntime.remove(block);block.loadWithComponents(saved,level.registryAccess());BlueprintBlockRuntime.observe(block);BlueprintEntityEvents.clear();CreatorWorkbenchService.start(server,workspace);}catch(Exception error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(19,()->check(world.get(bw)==2&&world.get(ew)==2&&BlueprintDeferredRuntime.rows().isEmpty(),"reload neither resets nor prematurely fires local clocks"));
            h.runAfterDelay(22,()->{check(BlueprintDeferredRuntime.rows().size()==4,"original local clock still reaches tick 20");check(BlueprintDeferredRuntime.rows().stream().allMatch(t->t.actor()==null&&t.participant()!=null&&t.participant().player()==null),"automatic input does not borrow previous user or recipient as actor");b.setPos(pos.getX()+30,pos.getY(),pos.getZ());level.setDayTime(12000);CreatorWorkbenchService.start(server,workspace);});
            h.runAfterDelay(26,()->{check(world.get(bw)==4&&world.get(ew)==4,"accepted clock waits complete after input window closes");check(mod.getHolderBridge().ofPlayer(a).get(personal)==2&&mod.getHolderBridge().ofPlayer(b).get(personal)==2,"moving away does not change the saved audience without a cancellation mount");check(BlueprintDeferredRuntime.rows().isEmpty(),"reloaded wait executes exactly once");});
            h.runAfterDelay(42,()->{check(world.get(bw)==4&&world.get(ew)==4&&BlueprintDeferredRuntime.rows().isEmpty(),"closed window skips next period");level.setDayTime(1000);});
            h.runAfterDelay(45,()->check(world.get(bw)==4&&world.get(ew)==4&&BlueprintDeferredRuntime.rows().isEmpty(),"opening window does not replay the skipped period"));
            h.runAfterDelay(66,()->{try{check(world.get(bw)==5&&world.get(ew)==5,"next local point selects only the still-near A");check(mod.getHolderBridge().ofPlayer(a).get(personal)==3&&mod.getHolderBridge().ofPlayer(b).get(personal)==2,"periodic range is freshly selected, never historical actor");check(BlueprintDeferredRuntime.rows().isEmpty(),"no duplicate pending tasks");RealityMod.LOGGER.info("OBJECT_PERIODIC_ANY_NATIVE_PASS native block/entity actions, opposite event order, independent local clocks, two recipients, no borrowed actor, reload, accepted delay and window skip/reopen");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

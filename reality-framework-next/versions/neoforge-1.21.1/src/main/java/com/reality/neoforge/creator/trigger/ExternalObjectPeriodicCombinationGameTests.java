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

/** P1: native physical inputs plus neutral clocks, not a container regression. */
@GameTestHolder("reality_object_periodic_combination_qa") @PrefixGameTestTemplate(false)
public final class ExternalObjectPeriodicCombinationGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static void configure(JsonObject doc,String mode){
        var t=ExternalEntityEventGameTests.node(doc,"use");t.addProperty("event","interact");
        t.add("events",JsonParser.parseString("[\"interact\",\"tick\"]"));t.addProperty("eventMode",mode);t.addProperty("ticks",20);
        t.add("players",JsonParser.parseString("{\"mode\":\"user\"}"));
        t.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}}"));
    }
    @GameTest(template="empty",batch="object_periodic_combination",timeoutTicks=70)
    public static void all_and_ordered_clocks_isolate_participants_and_survive_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("object-combination-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);
        var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var pos=h.absolutePos(new BlockPos(2,2,2));
        var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);pig.discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var bd=ExternalTimingIntegrationGameTests.blockDocument();configure(bd,"all");ExternalContentDelivery.give(a,bd,"timing-block");
            level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"native placement");
            var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"physical block");
            var ed=ExternalEntityEventGameTests.document();ExternalEntityEventGameTests.event(ed,"use","interact","{\"mode\":\"user\"}","target","entityevent:player",1);
            ExternalEntityEventGameTests.output(ed,"use","world","world","entityevent:world",1);configure(ed,"ordered");ExternalContentDelivery.give(a,ed,"entity-events");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(ed,"entity-events").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"native entity");
            var world=mod.getHolderBridge().ofLevel(level);var bw=VariableId.parse("timingqa:world");var ew=VariableId.parse("entityevent:world");var personal=VariableId.parse("entityevent:player");
            world.set(bw,0);world.set(ew,0);for(var p:List.of(a,b))mod.getHolderBridge().ofPlayer(p).set(personal,0);
            level.getBlockState(pos).useWithoutItem(level,a,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));a.interactOn(pig,InteractionHand.MAIN_HAND);
            check(BlueprintDeferredRuntime.rows().isEmpty(),"one action alone does not accept a delay");
            h.runAfterDelay(8,()->{try{var saved=block.saveWithFullMetadata(level.registryAccess());BlueprintBlockRuntime.remove(block);block.loadWithComponents(saved,level.registryAccess());BlueprintBlockRuntime.observe(block);BlueprintEntityEvents.clear();CreatorWorkbenchService.start(server,workspace);}catch(Exception error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(22,()->{
                var waits=BlueprintDeferredRuntime.rows();check(waits.size()==2,"only A completed both combinations");
                check(waits.stream().allMatch(t->t.actor()==null&&t.participant()!=null&&a.getUUID().equals(t.participant().player())),"neutral clock keeps participant but never invents actor");
                check(world.get(bw)==0&&world.get(ew)==0,"accepted explicit delay is still pending");
            });
            h.runAfterDelay(26,()->{check(world.get(bw)==1&&world.get(ew)==1,"A completes both once across reload");check(mod.getHolderBridge().ofPlayer(a).get(personal)==1&&mod.getHolderBridge().ofPlayer(b).get(personal)==0,"recipient is the original participant");});
            h.runAfterDelay(27,()->{level.getBlockState(pos).useWithoutItem(level,b,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));b.interactOn(pig,InteractionHand.MAIN_HAND);check(BlueprintDeferredRuntime.rows().size()==1,"ALL accepts earlier clock; ORDERED waits for next clock");});
            h.runAfterDelay(32,()->check(world.get(bw)==2&&world.get(ew)==1,"B used only its own ALL clock credit"));
            h.runAfterDelay(33,()->{level.getBlockState(pos).useWithoutItem(level,b,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));check(BlueprintDeferredRuntime.rows().isEmpty(),"consumed period cannot complete next action early");});
            h.runAfterDelay(46,()->{try{
                check(world.get(bw)==3&&world.get(ew)==2,"next period completes B and does not replay A");
                check(mod.getHolderBridge().ofPlayer(a).get(personal)==1&&mod.getHolderBridge().ofPlayer(b).get(personal)==1,"personal progress never pooled");
                check(BlueprintDeferredRuntime.rows().isEmpty(),"no duplicate waits");
                RealityMod.LOGGER.info("OBJECT_PERIODIC_COMBINATION_NATIVE_PASS ALL and ORDERED, actual A/B input, neutral local clock, one-shot credit, NBT reload and original delayed recipient");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

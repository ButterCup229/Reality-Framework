package com.reality.neoforge.creator.trigger;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalEntityEventGameTests;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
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

/** Only the newly connected funded physical delays. No old container or full-suite replay. */
@GameTestHolder("reality_object_budget_delay_qa") @PrefixGameTestTemplate(false)
public final class ExternalObjectBudgetDelayGameTests {
    private static void check(boolean value,String why){if(!value)throw new GameTestAssertException(why);}
    private static JsonObject delay(){return JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":10,\"exit\":\"continue\"}").getAsJsonObject();}
    private static void postRefund(JsonObject doc,String trigger,String source,String ref){
        var board=ExternalEntityEventGameTests.board(doc);var node=JsonParser.parseString("{\"id\":\"post\",\"type\":\"check\",\"mode\":\"all\",\"priority\":1,\"conditions\":[{\"source\":\"self\",\"ref\":\"timer:timingqa:charge\",\"op\":\">=\",\"right\":\"number\",\"value\":0}]}").getAsJsonObject();
        var condition=node.getAsJsonArray("conditions").get(0).getAsJsonObject();condition.addProperty("source",source);condition.addProperty("ref",ref);board.getAsJsonArray("nodes").add(node);
        ExternalEntityEventGameTests.edge(board,trigger,"post");ExternalEntityEventGameTests.output(doc,"post","refund",source,ref,0);ExternalEntityEventGameTests.node(doc,"refund").addProperty("value",.125);
        for(var raw:board.getAsJsonArray("edges")){var edge=raw.getAsJsonObject();if(edge.get("from").getAsString().equals("post"))edge.addProperty("port","yes");}
    }
    @GameTest(template="empty",batch="object_budget_delay_block",timeoutTicks=55)
    public static void block_group_pays_once_and_preserves_paid_wait_after_native_break(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("block-budget-delay-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var pos=h.absolutePos(new BlockPos(2,2,2));var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=ExternalTimingIntegrationGameTests.blockDocument();var mounts=ExternalEntityEventGameTests.node(doc,"use").getAsJsonObject("mounts");mounts.add("timer",delay());var value=mounts.getAsJsonObject("budget").getAsJsonObject("value");value.addProperty("initial",4);value.addProperty("capacity",4);value.addProperty("cost",1);value.addProperty("interval",1000);
            doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"timingqa:player\",\"domain\":\"player\",\"initial\":0}"));ExternalEntityEventGameTests.output(doc,"use","player","target","timingqa:player",1);postRefund(doc,"use","self","timer:timingqa:charge");
            ExternalContentDelivery.give(a,doc,"timing-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"actual block placed");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"physical source exists");var bridge=mod.getHolderBridge();var world=bridge.ofLevel(level);var total=VariableId.parse("timingqa:world");var player=VariableId.parse("timingqa:player");world.set(total,0);for(var p:List.of(a,b))bridge.ofPlayer(p).set(player,0);
            var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);var self=new StudioDataInput.Subject(VariableDomain.BLOCK,null);var charge=VariableId.parse("timingqa:charge");
            level.getBlockState(pos).useWithoutItem(level,a,hit);check(BlueprintDeferredRuntime.rows().size()==2&&world.get(total)==0,"A pays once for two deferred recipients");check(BlueprintBlockRuntime.timerValue(block,self,charge,null,null).orElseThrow()==3,"one debit for the audience");
            b.setPos(pos.getX()+12,pos.getY(),pos.getZ());level.getBlockState(pos).useWithoutItem(level,a,hit);check(BlueprintBlockRuntime.timerValue(block,self,charge,null,null).orElseThrow()==3,"audience change cannot spend another round");b.setPos(pos.getX()+3,pos.getY(),pos.getZ());level.getBlockState(pos).useWithoutItem(level,b,hit);check(BlueprintDeferredRuntime.rows().size()==4&&BlueprintBlockRuntime.timerValue(block,self,charge,null,null).orElseThrow()==2,"B independently pays one group");
            check(!block.getUpdateTag(level.registryAccess()).contains("timeBudgets"),"no private clocks in player chunk packet");
            CreatorWorkbenchService.start(server,workspace);BlueprintBlockRuntime.observe(block);
            h.runAfterDelay(14,()->{try{
                check(world.get(total)==4&&bridge.ofPlayer(a).get(player)==2&&bridge.ofPlayer(b).get(player)==2,"original recipients survive queue/runtime reload");check(BlueprintBlockRuntime.timerValue(block,self,charge,null,null).orElseThrow()==2.5,"current-source delayed timer outputs, no second debit");check(BlueprintDeferredRuntime.rows().isEmpty(),"paid groups finished");
                level.getBlockState(pos).useWithoutItem(level,a,hit);check(BlueprintDeferredRuntime.rows().size()==2,"next accepted A action gets its own delay");check(a.gameMode.destroyBlock(pos),"native break destroys source");check(BlueprintDeferredRuntime.rows().stream().allMatch(CanvasDeferredStore.Task::destroyed),"queue records confirmed destruction");CreatorWorkbenchService.start(server,workspace);
            }catch(Exception error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(29,()->{try{
                check(world.get(total)==6&&bridge.ofPlayer(a).get(player)==3&&bridge.ofPlayer(b).get(player)==3&&BlueprintDeferredRuntime.rows().isEmpty(),"accepted player/world output survives removal, missing timer branch skips");RealityMod.LOGGER.info("OBJECT_BUDGET_BLOCK_DELAY_NATIVE_PASS actual placement/use, single debit per audience, participant lock across audience changes, B independent, current timer output, reload and native break");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    @GameTest(template="empty",batch="object_budget_delay_entity",timeoutTicks=55)
    public static void entity_hit_participant_is_not_a_fabricated_actor_and_death_keeps_paid_outputs(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("entity-budget-delay-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.damageable=true;var b=new ExternalEditorGameTests.Actor(level);b.damageable=true;var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;pig.discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=ExternalEntityEventGameTests.document();ExternalEntityEventGameTests.event(doc,"hit","attack","{\"mode\":\"target\"}","target","entityevent:player",1);ExternalEntityEventGameTests.output(doc,"hit","world","world","entityevent:world",1);ExternalEntityEventGameTests.output(doc,"hit","own","self","entityevent:own",1);
            var mounts=new JsonObject();var budget=ExternalEntityEventGameTests.node(ExternalTimingIntegrationGameTests.blockDocument(),"use").getAsJsonObject("mounts").getAsJsonObject("budget").deepCopy();var value=budget.getAsJsonObject("value");value.addProperty("scope","player");value.addProperty("initial",2);value.addProperty("capacity",2);value.addProperty("cost",1);value.addProperty("interval",1000);mounts.add("budget",budget);mounts.add("timer",delay());ExternalEntityEventGameTests.node(doc,"hit").add("mounts",mounts);postRefund(doc,"hit","target","timer:timingqa:charge");
            ExternalContentDelivery.give(a,doc,"entity-events");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(doc,"entity-events").entity().id());pig.moveTo(h.absolutePos(new BlockPos(1,2,1)).getCenter());pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"live physical entity");a.setPos(pig.getX()+1,pig.getY(),pig.getZ());b.setPos(pig.getX()+2,pig.getY(),pig.getZ());
            var field=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");field.setAccessible(true);for(var p:List.of(a,b))field.setInt(p,0);
            var bridge=mod.getHolderBridge();var world=bridge.ofLevel(level);var w=VariableId.parse("entityevent:world");var v=VariableId.parse("entityevent:player");var own=VariableId.parse("entityevent:own");world.set(w,0);for(var p:List.of(a,b))bridge.ofPlayer(p).set(v,0);
            check(a.hurt(level.damageSources().mobAttack(pig),1),"native entity attack A");a.invulnerableTime=0;check(a.hurt(level.damageSources().mobAttack(pig),1),"second real hit during delay");check(b.hurt(level.damageSources().mobAttack(pig),1),"native entity attack B");
            check(BlueprintDeferredRuntime.rows().size()==2&&BlueprintDeferredRuntime.rows().stream().allMatch(t->t.actor()==null&&t.waitingParticipant().player().equals(t.target())),"victim participant preserved without inventing actor");check(world.get(w)==0,"no early output");
            CreatorWorkbenchService.start(server,workspace);BlueprintEntityEvents.tick(new net.neoforged.neoforge.event.tick.EntityTickEvent.Post(pig));
            h.runAfterDelay(14,()->{try{
                check(world.get(w)==2&&bridge.ofPlayer(a).get(v)==1&&bridge.ofPlayer(b).get(v)==1&&bridge.ofEntity(pig).get(own)==2,"each original victim and real entity receive correct output after reload");var target=new StudioDataInput.Subject(VariableDomain.PLAYER,StudioDataInput.Role.TARGET);for(var p:List.of(a,b))check(BlueprintEntityEvents.timerValue(pig,target,VariableId.parse("timingqa:charge"),null,p).orElseThrow()==1.125,"original hit-player credit used once and refunded fraction");
                a.invulnerableTime=0;check(a.hurt(level.damageSources().mobAttack(pig),1),"fresh later hit accepted");check(BlueprintDeferredRuntime.rows().size()==1,"one later wait");pig.invulnerableTime=0;check(pig.hurt(level.damageSources().generic(),1000),"native death");check(BlueprintDeferredRuntime.rows().getFirst().destroyed(),"confirmed entity death recorded");CreatorWorkbenchService.start(server,workspace);
            }catch(Exception error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(29,()->{try{
                check(world.get(w)==3&&bridge.ofPlayer(a).get(v)==2&&bridge.ofPlayer(b).get(v)==1&&BlueprintDeferredRuntime.rows().isEmpty(),"death does not invent another input or borrow B; accepted effects continue");RealityMod.LOGGER.info("OBJECT_BUDGET_ENTITY_DELAY_NATIVE_PASS native mob hits, actual participant distinct from actor, personal A/B balances, duplicate hit blocked, queue reload, timer output and native death");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

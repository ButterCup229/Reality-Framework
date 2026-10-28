package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_item_budget_delay_qa") @PrefixGameTestTemplate(false)
public final class ExternalItemBudgetDelayGameTests {
    private static void check(boolean value,String why){if(!value)throw new GameTestAssertException(why);}
    private static JsonObject document(boolean postCheck){
        var doc=ExternalItemBudgetGameTests.document("player");var board=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.addProperty("id",postCheck?"item-paid-transfer":"item-paid-destroyed");var nodes=board.getAsJsonArray("nodes");var trigger=nodes.get(2).getAsJsonObject();
        var mounts=trigger.getAsJsonObject("mounts");var value=mounts.getAsJsonObject("budget").getAsJsonObject("value");value.addProperty("initial",1);value.addProperty("interval",100);
        mounts.add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":12,\"exit\":\"continue\"}"));
        nodes.add(JsonParser.parseString("{\"id\":\"refund\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"actor\",\"ref\":\"timer:itembudgetqa:charge\",\"value\":0.25}"));
        var edges=board.getAsJsonArray("edges");edges.add(JsonParser.parseString("{\"from\":\"t\",\"to\":\"refund\",\"port\":\"next\"}"));
        if(postCheck){
            nodes.add(JsonParser.parseString("{\"id\":\"post\",\"type\":\"check\",\"priority\":1,\"mode\":\"all\",\"conditions\":[{\"source\":\"actor\",\"ref\":\"timer:itembudgetqa:charge\",\"op\":\"==\",\"right\":\"number\",\"value\":0}]}"));
            for(var edge:edges){var e=edge.getAsJsonObject();if(e.get("from").getAsString().equals("t")){e.addProperty("from","post");e.addProperty("port","yes");}}
            edges.add(JsonParser.parseString("{\"from\":\"t\",\"to\":\"post\",\"port\":\"next\"}"));
        }
        return doc;
    }
    @GameTest(template="empty",batch="item_budget_delay",timeoutTicks=65)
    public static void physical_paid_wait_keeps_original_actor_and_item_after_transfer_or_destruction(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=data.resolve("item-paid-delay-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var done=new boolean[1];var ground=new ItemEntity[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;if(ground[0]!=null)ground[0].discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,isolated);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            ExternalContentDelivery.give(a,document(true),"item-paid-transfer");var original=a.getMainHandItem();var item=BlueprintItem.definition(original,level).orElseThrow();var bridge=mod.getHolderBridge();var score=VariableId.parse("itembudgetqa:score");var w=VariableId.parse("itembudgetqa:world");var own=VariableId.parse("itembudgetqa:self");var world=bridge.ofLevel(level);
            world.set(w,0);bridge.ofPlayer(a).set(score,0);bridge.ofPlayer(b).set(score,0);BlueprintFunctionRuntime.tick(level,a,original);original.use(level,a,InteractionHand.MAIN_HAND);
            check(BlueprintDeferredRuntime.rows().size()==1&&world.get(w)==0,"funded use schedules instead of running immediately");
            check(BlueprintItemTimeBudgets.read(original,level,item,a.getUUID(),"itembudgetqa:charge").orElse(-1)==0,"debit committed at acceptance");
            a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.setItemInHand(InteractionHand.MAIN_HAND,original);original.use(level,b,InteractionHand.MAIN_HAND);
            check(BlueprintDeferredRuntime.rows().size()==1&&BlueprintItemTimeBudgets.read(original,level,item,b.getUUID(),"itembudgetqa:charge").orElse(-1)==1,"pending original item blocks new holder without spending B credit");
            h.runAfterDelay(4,()->CreatorWorkbenchService.start(server,isolated));
            h.runAfterDelay(16,()->{try{
                check(world.get(w)==1&&bridge.ofPlayer(a).get(score)==1&&bridge.ofPlayer(b).get(score)==0,"post-delay actor is original A, not current holder B");
                check(bridge.ofItemStack(b.getMainHandItem()).get(own)==1,"original item follows B and receives its own output");
                check(BlueprintItemTimeBudgets.read(original,level,item,a.getUUID(),"itembudgetqa:charge").orElse(-1)==.25,"delayed timer check and output use original A credit without another debit");
                check(BlueprintDeferredRuntime.rows().isEmpty(),"queue completes after restart");
                ExternalContentDelivery.give(a,document(false),"item-paid-destroyed");var doomed=a.getMainHandItem();doomed.use(level,a,InteractionHand.MAIN_HAND);check(BlueprintDeferredRuntime.rows().size()==1,"second source accepted delay");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                ground[0]=new ItemEntity(level,a.getX(),a.getY()+2,a.getZ(),doomed);ground[0].setNeverPickUp();check(level.addFreshEntity(ground[0]),"real source dropped");ground[0].hurt(level.damageSources().lava(),100);check(ground[0].isRemoved()&&BlueprintDeferredRuntime.rows().getFirst().destroyed(),"native destruction is known, not a missing-source guess");
                CreatorWorkbenchService.start(server,isolated);
            }catch(Exception error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(35,()->{try{
                check(world.get(w)==2&&bridge.ofPlayer(a).get(score)==2&&bridge.ofPlayer(b).get(score)==0,"destroyed original retains already accepted actor/world outputs");
                check(bridge.ofItemStack(b.getMainHandItem()).get(own)==1&&BlueprintItemTimeBudgets.read(original,level,item,a.getUUID(),"itembudgetqa:charge").orElse(-1)==.25,"does not borrow other physical item or write destroyed source credit");
                check(BlueprintDeferredRuntime.rows().isEmpty(),"all accepted waits finish once");
                RealityMod.LOGGER.info("ITEM_BUDGET_DELAY_NATIVE_PASS funded real use, debit before wait, current timer condition/output, transfer A-to-B, original actor, blocked B credit, both stores reload, native destruction and surviving actor/world effects");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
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

@GameTestHolder("reality_sequence_budget_qa") @PrefixGameTestTemplate(false)
public final class ExternalSequenceBudgetGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject document(String kind){
        var doc=ExternalSequenceTriggerGameTests.document(kind);var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");
        var board=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var nodes=board.getAsJsonArray("nodes");
        for(int index:List.of(1,3)){
            var n=nodes.get(index).getAsJsonObject();var mounts=JsonParser.parseString("{\"budget\":{\"enabled\":true,\"id\":\"budgetqa:first\",\"name\":\"步骤储量\",\"value\":{\"mode\":\"pause_ready\",\"scope\":\"player\",\"unit\":\"tick\",\"interval\":8,\"increment\":1,\"threshold\":1,\"capacity\":1,\"cost\":1,\"initial\":0}}}").getAsJsonObject();
            mounts.getAsJsonObject("budget").addProperty("id","budgetqa:"+(index==1?"first_":"last_")+kind);
            if(index==1){mounts.getAsJsonObject("budget").getAsJsonObject("value").addProperty("initial",1);mounts.getAsJsonObject("budget").getAsJsonObject("value").addProperty("interval",1000);}
            n.add("mounts",mounts);
            if(!kind.equals("item"))n.add("players",JsonParser.parseString("{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":16}}"));
        }
        studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"budgetqa:early_"+kind+"\",\"domain\":\"world\",\"initial\":0}"));
        nodes.add(JsonParser.parseString("{\"id\":\"early\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\"budgetqa:early_"+kind+"\",\"value\":1}"));
        board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"first\",\"to\":\"early\",\"port\":\"next\"}"));return doc;
    }
    @GameTest(template="empty",batch="sequence_budget",timeoutTicks=32)
    public static void step_credit_fanout_personal_progress_and_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("sequence-budget-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var pos=h.absolutePos(new BlockPos(2,2,2));var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);pig.discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var player:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            ExternalContentDelivery.give(a,document("block"),"sequence-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"native placement");var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"actual block");
            var entity=document("entity");ExternalContentDelivery.give(a,entity,"sequence-entity");pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(entity,"sequence-entity").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"actual entity");
            a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ExternalContentDelivery.give(a,document("item"),"sequence-item");var stack=a.getMainHandItem();
            var world=mod.getHolderBridge().ofLevel(level);var gate=VariableId.parse("sequenceqa:gate");world.set(gate,10);for(String kind:List.of("item","block","entity")){world.set(VariableId.parse("sequenceqa:"+kind),0);world.set(VariableId.parse("budgetqa:early_"+kind),0);}
            java.util.function.Consumer<ExternalEditorGameTests.Actor> input=player->{a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);player.setItemInHand(InteractionHand.MAIN_HAND,stack);stack.use(level,player,InteractionHand.MAIN_HAND);level.getBlockState(pos).useWithoutItem(level,player,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));player.interactOn(pig,InteractionHand.MAIN_HAND);};
            java.util.function.BiConsumer<String,Integer> count=(prefix,expected)->{for(String kind:List.of("item","block","entity")){double actual=world.get(VariableId.parse(prefix+kind));int wanted=expected*(kind.equals("item")?1:2);check(actual==wanted,kind+" "+prefix+" expected "+wanted+" got "+actual);}};
            input.accept(a);count.accept("budgetqa:early_",1);count.accept("sequenceqa:",0);
            h.runAfterDelay(2,()->guarded.accept(()->{input.accept(a);count.accept("sequenceqa:",0);count.accept("budgetqa:early_",1);}));
            h.runAfterDelay(4,()->guarded.accept(()->{var saved=block.saveWithFullMetadata(level.registryAccess());BlueprintBlockRuntime.remove(block);block.loadWithComponents(saved,level.registryAccess());BlueprintBlockRuntime.observe(block);BlueprintEntityEvents.clear();CreatorWorkbenchService.start(server,workspace);}));
            h.runAfterDelay(6,()->guarded.accept(()->{input.accept(b);count.accept("sequenceqa:",0);count.accept("budgetqa:early_",2);}));
            h.runAfterDelay(11,()->guarded.accept(()->{world.set(gate,50);input.accept(a);count.accept("sequenceqa:",0);}));
            h.runAfterDelay(12,()->guarded.accept(()->{world.set(gate,10);count.accept("sequenceqa:",0);input.accept(a);count.accept("sequenceqa:",1);count.accept("budgetqa:early_",2);}));
            h.runAfterDelay(14,()->guarded.accept(()->{try{input.accept(b);count.accept("sequenceqa:",2);count.accept("budgetqa:early_",2);RealityMod.LOGGER.info("SEQUENCE_BUDGET_NATIVE_PASS item/block/entity source fanout, per-step debit, fresh funded action, A/B transfer, current guards, NBT/service reload");h.succeed();}finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
}

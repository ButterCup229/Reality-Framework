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

@GameTestHolder("reality_sequence_qa") @PrefixGameTestTemplate(false)
public final class ExternalSequenceTriggerGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    static JsonObject document(String kind){
        var doc=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"sequenceqa:gate","domain":"world","initial":10}],"canvas":{"boards":[{"id":"sequence","name":"连续当前值检查","nodes":[
            {"id":"root","type":"object","kind":"item","props":{}},
            {"id":"first","type":"trigger","event":"use_air"},
            {"id":"guard","type":"check","mode":"all","priority":5,"conditions":[{"source":"world","ref":"sequenceqa:gate","op":"<=","right":"number","value":20}]},
            {"id":"last","type":"trigger","event":"use_air"},
            {"id":"out","type":"effect","effect":"add","target":"world","ref":"sequenceqa:item","value":1}],
            "edges":[{"from":"root","to":"first","port":"next"},{"from":"first","to":"guard","port":"next"},{"from":"guard","to":"last","port":"yes"},{"from":"last","to":"out","port":"next"}]}]}}}}
            """).getAsJsonObject();
        var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");var board=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();board.addProperty("id","sequence-"+kind);
        studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"sequenceqa:"+kind+"\",\"domain\":\"world\",\"initial\":0}"));
        var nodes=board.getAsJsonArray("nodes");var root=nodes.get(0).getAsJsonObject();root.addProperty("kind",kind);root.getAsJsonObject("props").addProperty("appearance",kind.equals("item")?"minecraft:stick":kind.equals("block")?"minecraft:stone":"minecraft:pig");nodes.get(4).getAsJsonObject().addProperty("ref","sequenceqa:"+kind);
        if(kind.equals("item")){
            nodes.add(JsonParser.parseString("{\"id\":\"use\",\"type\":\"function\",\"parentId\":\"root\",\"ability\":\"use_air\",\"enabled\":true,\"params\":{}}"));
            board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"use\",\"port\":\"next\",\"mount\":true}"));
        }else for(int i:List.of(1,3)){var trigger=nodes.get(i).getAsJsonObject();trigger.addProperty("event","interact");trigger.add("players",JsonParser.parseString("{\"mode\":\"user\"}"));}
        // One distinct event but two card steps catches accidental normalization against
        // the envelope's event union instead of the sequence's actual stage count.
        for(int i:List.of(1,3)){var trigger=nodes.get(i).getAsJsonObject();var events=new JsonArray();events.add(trigger.get("event").getAsString());trigger.add("events",events);trigger.addProperty("eventMode",i==1?"all":"ordered");}
        return doc;
    }
    @GameTest(template="empty",batch="sequence",timeoutTicks=40)
    public static void consecutive_real_inputs_recheck_live_values_and_keep_physical_progress(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("sequence-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var pos=h.absolutePos(new BlockPos(2,2,2));var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);pig.discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var player:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            ExternalContentDelivery.give(a,waitingDocument("block"),"sequence-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"native placement");var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"actual placed block");
            var entity=waitingDocument("entity");ExternalContentDelivery.give(a,entity,"sequence-entity");pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(entity,"sequence-entity").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"actual entity");
            a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ExternalContentDelivery.give(a,waitingDocument("item"),"sequence-item");
            var world=mod.getHolderBridge().ofLevel(level);var gate=VariableId.parse("sequenceqa:gate");world.set(gate,10);for(String kind:List.of("item","block","entity"))world.set(VariableId.parse("sequenceqa:"+kind),0);
            Runnable inputA=()->{a.getMainHandItem().use(level,a,InteractionHand.MAIN_HAND);level.getBlockState(pos).useWithoutItem(level,a,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));a.interactOn(pig,InteractionHand.MAIN_HAND);};
            Runnable inputB=()->{level.getBlockState(pos).useWithoutItem(level,b,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));b.interactOn(pig,InteractionHand.MAIN_HAND);};
            java.util.function.IntConsumer count=expected->{for(String kind:List.of("item","block","entity"))check(world.get(VariableId.parse("sequenceqa:"+kind))==expected,kind+" expected "+expected);};
            inputA.run();count.accept(0);
            h.runAfterDelay(2,()->guarded.accept(()->{world.set(gate,50);inputA.run();count.accept(0);}));
            h.runAfterDelay(4,()->guarded.accept(()->{world.set(gate,10);count.accept(0);var saved=block.saveWithFullMetadata(level.registryAccess());BlueprintBlockRuntime.remove(block);block.loadWithComponents(saved,level.registryAccess());BlueprintBlockRuntime.observe(block);BlueprintEntityEvents.clear();CreatorWorkbenchService.start(server,workspace);}));
            h.runAfterDelay(6,()->guarded.accept(()->{count.accept(0);inputA.run();count.accept(1);inputB.run();count.accept(1);}));
            h.runAfterDelay(8,()->guarded.accept(()->{inputA.run();count.accept(1);inputB.run();count.accept(1);}));
            h.runAfterDelay(12,()->guarded.accept(()->{inputB.run();check(world.get(VariableId.parse("sequenceqa:block"))==2&&world.get(VariableId.parse("sequenceqa:entity"))==2,"B has separate progress and deadline");}));
            h.runAfterDelay(14,()->guarded.accept(()->{try{inputA.run();check(world.get(VariableId.parse("sequenceqa:item"))==2&&world.get(VariableId.parse("sequenceqa:block"))==3&&world.get(VariableId.parse("sequenceqa:entity"))==3,"completion is consumed and A remains independent");RealityMod.LOGGER.info("SEQUENCE_NATIVE_PASS staged ALL/ORDERED intermediate waits, real item use, block/entity interaction, current value guard, no auto replay, A/B progress, NBT/service reload while waiting");h.succeed();}finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
    private static JsonObject waitingDocument(String kind){var doc=document(kind);var nodes=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes");nodes.get(1).getAsJsonObject().add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"ticks\":5,\"unit\":\"tick\",\"exit\":\"continue\"}}"));return doc;}
}

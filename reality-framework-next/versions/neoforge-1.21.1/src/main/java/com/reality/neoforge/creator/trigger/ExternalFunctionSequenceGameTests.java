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

@GameTestHolder("reality_function_sequence_qa") @PrefixGameTestTemplate(false)
public final class ExternalFunctionSequenceGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    static JsonObject document(String kind){
        var doc=ExternalSequenceTriggerGameTests.document(kind);var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");
        var board=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var nodes=board.getAsJsonArray("nodes");
        var first=nodes.get(1).getAsJsonObject();first.remove("event");first.remove("events");first.remove("eventMode");first.addProperty("type","function");first.addProperty("parentId","root");first.addProperty("ability","tick");first.addProperty("enabled",true);
        first.add("params",JsonParser.parseString("{\"timerMode\":\"once\",\"delay\":3,\"repeat\":1}"));board.getAsJsonArray("edges").get(0).getAsJsonObject().addProperty("mount",true);
        nodes.get(3).getAsJsonObject().remove("players");return doc;
    }
    @GameTest(template="empty",batch="function_sequence",timeoutTicks=35)
    public static void once_function_then_real_action_keeps_clock_guards_and_participants(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("function-sequence-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var pos=h.absolutePos(new BlockPos(2,2,2));var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);pig.discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var player:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            ExternalContentDelivery.give(a,document("block"),"sequence-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"native placement");var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"actual placed block");
            var entity=document("entity");ExternalContentDelivery.give(a,entity,"sequence-entity");pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(entity,"sequence-entity").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"actual entity");
            a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ExternalContentDelivery.give(a,document("item"),"sequence-item");
            var world=mod.getHolderBridge().ofLevel(level);var gate=VariableId.parse("sequenceqa:gate");world.set(gate,10);for(String kind:List.of("item","block","entity"))world.set(VariableId.parse("sequenceqa:"+kind),0);
            Runnable inputA=()->{a.getMainHandItem().use(level,a,InteractionHand.MAIN_HAND);level.getBlockState(pos).useWithoutItem(level,a,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));a.interactOn(pig,InteractionHand.MAIN_HAND);};
            java.util.function.IntConsumer count=expected->{for(String kind:List.of("item","block","entity"))check(world.get(VariableId.parse("sequenceqa:"+kind))==expected,kind+" expected "+expected);};
            BlueprintFunctionRuntime.tick(level,a,a.getMainHandItem());h.onEachTick(()->{if(!done[0])BlueprintFunctionRuntime.tick(level,a,a.getMainHandItem());});
            inputA.run();count.accept(0);
            h.runAfterDelay(6,()->guarded.accept(()->{count.accept(0);world.set(gate,50);inputA.run();count.accept(0);var saved=block.saveWithFullMetadata(level.registryAccess());BlueprintBlockRuntime.remove(block);block.loadWithComponents(saved,level.registryAccess());BlueprintBlockRuntime.observe(block);BlueprintEntityEvents.clear();CreatorWorkbenchService.start(server,workspace);}));
            h.runAfterDelay(8,()->guarded.accept(()->{world.set(gate,10);count.accept(0);inputA.run();count.accept(1);level.getBlockState(pos).useWithoutItem(level,b,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));b.interactOn(pig,InteractionHand.MAIN_HAND);check(world.get(VariableId.parse("sequenceqa:block"))==2&&world.get(VariableId.parse("sequenceqa:entity"))==2,"neutral once input collected independently for B");}));
            h.runAfterDelay(12,()->guarded.accept(()->{try{inputA.run();check(world.get(VariableId.parse("sequenceqa:item"))==1&&world.get(VariableId.parse("sequenceqa:block"))==2&&world.get(VariableId.parse("sequenceqa:entity"))==2,"source once clock does not restart after completion");RealityMod.LOGGER.info("FUNCTION_SEQUENCE_NATIVE_PASS item block entity, actual follow-up input, once source, live guard, player isolation, NBT/service reload");h.succeed();}finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
}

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

@GameTestHolder("reality_sequence_cancel_qa") @PrefixGameTestTemplate(false)
public final class ExternalSequenceCancelGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject document(String kind,BlockPos pos){
        var doc=ExternalSequenceTriggerGameTests.document(kind);var node=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(1).getAsJsonObject();
        var mounts=JsonParser.parseString("""
            {"range":{"enabled":true,"mode":"inside","region":{"subject":"actor","shape":"sphere","origin":"fixed","dimension":"minecraft:overworld","centerX":0,"centerY":0,"centerZ":0,"radius":8}},"timer":{"enabled":true,"mode":"delay","ticks":5,"unit":"tick","exit":"cancel"}}
            """).getAsJsonObject();
        var range=mounts.getAsJsonObject("range").getAsJsonObject("region");range.addProperty("centerX",pos.getX());range.addProperty("centerY",pos.getY());range.addProperty("centerZ",pos.getZ());node.add("mounts",mounts);return doc;
    }
    @GameTest(template="empty",batch="sequence_cancel",timeoutTicks=60)
    public static void middle_range_wait_cancels_durably_without_retargeting_or_synthetic_actions(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("sequence-cancel-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);var pos=h.absolutePos(new BlockPos(2,2,2));var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);pig.discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            CreatorWorkbenchService.start(server,workspace);for(var player:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());
            ExternalContentDelivery.give(a,document("block",pos),"sequence-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"native placement");var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"actual placed block");
            var entity= document("entity",pos);ExternalContentDelivery.give(a,entity,"sequence-entity");pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(entity,"sequence-entity").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"actual entity");
            a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ExternalContentDelivery.give(a,document("item",pos),"sequence-item");
            var world=mod.getHolderBridge().ofLevel(level);world.set(VariableId.parse("sequenceqa:gate"),10);for(String kind:List.of("item","block","entity"))world.set(VariableId.parse("sequenceqa:"+kind),0);
            java.util.function.Consumer<ExternalEditorGameTests.Actor> bodies=player->{level.getBlockState(pos).useWithoutItem(level,player,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));player.interactOn(pig,InteractionHand.MAIN_HAND);};
            java.util.function.IntConsumer count=expected->{for(String kind:List.of("item","block","entity"))check(world.get(VariableId.parse("sequenceqa:"+kind))==expected,kind+" expected "+expected);};
            a.getMainHandItem().use(level,a,InteractionHand.MAIN_HAND);bodies.accept(a);count.accept(0);
            check(BlueprintDeferredRuntime.rows().stream().filter(t->t.sequenceWait()&&t.status().equals("PENDING")).count()==3,"all three real sources registered cancellation guards");
            h.runAfterDelay(1,()->guarded.accept(()->bodies.accept(b)));
            h.runAfterDelay(2,()->guarded.accept(()->{var original=a.getMainHandItem();a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);b.setItemInHand(InteractionHand.MAIN_HAND,original);a.setPos(pos.getX()+20,pos.getY(),pos.getZ());}));
            h.runAfterDelay(4,()->guarded.accept(()->{
                check(BlueprintDeferredRuntime.rows().stream().filter(t->t.sequenceWait()&&t.status().equals("CANCELLED")).count()==3,"A leaving cancelled A's original item even in B's hand, not B's progress");
                var saved=block.saveWithFullMetadata(level.registryAccess());BlueprintBlockRuntime.remove(block);block.loadWithComponents(saved,level.registryAccess());BlueprintBlockRuntime.observe(block);BlueprintEntityEvents.clear();CreatorWorkbenchService.start(server,workspace);
                a.setPos(pos.getX()+2,pos.getY(),pos.getZ());count.accept(0);
            }));
            h.runAfterDelay(7,()->guarded.accept(()->{
                count.accept(0);b.getMainHandItem().use(level,b,InteractionHand.MAIN_HAND);bodies.accept(a);check(world.get(VariableId.parse("sequenceqa:item"))==0,"return and transfer never revive cancelled eligibility");bodies.accept(b);
                check(world.get(VariableId.parse("sequenceqa:block"))==1&&world.get(VariableId.parse("sequenceqa:entity"))==1,"B's separate uninterrupted wait completes only on real input");
            }));
            h.runAfterDelay(13,()->guarded.accept(()->{
                try{b.getMainHandItem().use(level,b,InteractionHand.MAIN_HAND);bodies.accept(a);
                    check(world.get(VariableId.parse("sequenceqa:item"))==1&&world.get(VariableId.parse("sequenceqa:block"))==2&&world.get(VariableId.parse("sequenceqa:entity"))==2,"fresh round succeeds independently");
                    check(BlueprintDeferredRuntime.rows().stream().noneMatch(t->t.sequenceWait()),"consumed and cancelled guards released, not accumulated forever");
                    RealityMod.LOGGER.info("SEQUENCE_CANCEL_NATIVE_PASS original actor across transfer, leave/return cancellation, A/B isolation, NBT/service reload, no synthetic event, fresh round and guard release");h.succeed();
                }finally{cleanup.run();}
            }));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
}

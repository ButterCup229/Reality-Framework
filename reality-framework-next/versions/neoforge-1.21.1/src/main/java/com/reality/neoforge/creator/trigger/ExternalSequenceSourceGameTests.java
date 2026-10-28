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

@GameTestHolder("reality_sequence_source_qa") @PrefixGameTestTemplate(false)
public final class ExternalSequenceSourceGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static JsonObject document(String kind,BlockPos pos){
        var doc=ExternalSequenceTriggerGameTests.document(kind);var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");
        var board=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();var nodes=board.getAsJsonArray("nodes");
        for(int i:List.of(1,3)){var n=nodes.get(i).getAsJsonObject();n.remove("events");n.remove("eventMode");n.addProperty("event","tick");n.addProperty("ticks",i==1?3:11);if(!kind.equals("item"))n.add("players",JsonParser.parseString("{\"mode\":\"none\"}"));}
        studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"sequenceqa:range_"+kind+"\",\"domain\":\"world\",\"initial\":0}"));
        for(String id:List.of("range-a","range-b")){
            var n=new JsonObject();n.addProperty("id",id);n.addProperty("type","trigger");n.addProperty("event","enter_range");
            var region=JsonParser.parseString("{\"subject\":\""+(kind.equals("item")?"actor":"target")+"\",\"shape\":\"box\",\"origin\":\"fixed\",\"dimension\":\"minecraft:overworld\"}").getAsJsonObject();
            region.addProperty("minX",pos.getX()+(id.equals("range-a")?-6:4));region.addProperty("maxX",pos.getX()+(id.equals("range-a")?-4:6));region.addProperty("minY",pos.getY()-2);region.addProperty("maxY",pos.getY()+3);region.addProperty("minZ",pos.getZ()-3);region.addProperty("maxZ",pos.getZ()+3);
            var range=new JsonObject();range.addProperty("enabled",true);range.addProperty("mode","enter");range.add("region",region);var mounts=new JsonObject();mounts.add("range",range);n.add("mounts",mounts);
            if(!kind.equals("item"))n.add("players",JsonParser.parseString("{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":24}}"));nodes.add(n);
        }
        nodes.add(JsonParser.parseString("{\"id\":\"range-out\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\"sequenceqa:range_"+kind+"\",\"value\":1}"));
        for(var pair:List.of(new String[]{"root","range-a"},new String[]{"range-a","range-b"},new String[]{"range-b","range-out"})){
            var edge=new JsonObject();edge.addProperty("from",pair[0]);edge.addProperty("to",pair[1]);edge.addProperty("port","next");board.getAsJsonArray("edges").add(edge);
        }
        return doc;
    }
    @GameTest(template="empty",batch="sequence_source",timeoutTicks=35)
    public static void independent_clocks_and_ranges_on_item_block_entity(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("sequence-source-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var leave=ExternalEditorGameTests.onlineForTest(server,a);var pos=h.absolutePos(new BlockPos(2,2,2));var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);pig.discard();leave.run();a.discard();CreatorWorkbenchService.start(server,data);};
        java.util.function.Consumer<Runnable> guarded=body->{try{body.run();}catch(Throwable failure){cleanup.run();throw failure;}};
        try{
            CreatorWorkbenchService.start(server,workspace);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
            ExternalContentDelivery.give(a,document("block",pos),"sequence-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX(),pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"native placement");check(level.getBlockEntity(pos) instanceof BlueprintBlockEntity,"actual block");
            var entity=document("entity",pos);ExternalContentDelivery.give(a,entity,"sequence-entity");pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(entity,"sequence-entity").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"actual entity");
            a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ExternalContentDelivery.give(a,document("item",pos),"sequence-item");var stack=a.getMainHandItem();
            var world=mod.getHolderBridge().ofLevel(level);world.set(VariableId.parse("sequenceqa:gate"),10);for(String kind:List.of("item","block","entity")){world.set(VariableId.parse("sequenceqa:"+kind),0);world.set(VariableId.parse("sequenceqa:range_"+kind),0);}
            java.util.function.BiConsumer<String,Integer> count=(prefix,expected)->{for(String kind:List.of("item","block","entity"))check(world.get(VariableId.parse("sequenceqa:"+prefix+kind))==expected,prefix+kind+" expected "+expected+" got "+world.get(VariableId.parse("sequenceqa:"+prefix+kind)));};
            BlueprintFunctionRuntime.tick(level,a,stack);h.onEachTick(()->{if(!done[0])BlueprintFunctionRuntime.tick(level,a,stack);});
            h.runAfterDelay(2,()->guarded.accept(()->a.setPos(pos.getX()-5,pos.getY(),pos.getZ())));
            h.runAfterDelay(4,()->guarded.accept(()->{count.accept("range_",0);a.setPos(pos.getX(),pos.getY(),pos.getZ());}));
            h.runAfterDelay(6,()->guarded.accept(()->a.setPos(pos.getX()-5,pos.getY(),pos.getZ())));
            h.runAfterDelay(8,()->guarded.accept(()->{count.accept("",0);count.accept("range_",0);a.setPos(pos.getX()+5,pos.getY(),pos.getZ());}));
            h.runAfterDelay(14,()->guarded.accept(()->{try{count.accept("",1);count.accept("range_",1);RealityMod.LOGGER.info("SEQUENCE_SOURCE_NATIVE_PASS independent 3/11 clocks and actual A/A/B crossings on item block entity");h.succeed();}finally{cleanup.run();}}));
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
}

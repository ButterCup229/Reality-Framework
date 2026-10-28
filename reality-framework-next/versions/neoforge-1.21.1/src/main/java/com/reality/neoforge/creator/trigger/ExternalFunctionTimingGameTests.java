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

@GameTestHolder("reality_function_timing_qa") @PrefixGameTestTemplate(false)
public final class ExternalFunctionTimingGameTests {
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    static JsonObject document(String kind){
        String appearance=kind.equals("entity")?"minecraft:pig":kind.equals("block")?"minecraft:stone":"minecraft:stick";
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"function-time","name":"功能来源时间","nodes":[
          {"id":"root","type":"object","kind":"item","props":{}},
          {"id":"clock","type":"function","parentId":"root","ability":"tick","enabled":true,"params":{"timerMode":"once","timeUnit":"tick","interval":7,"delay":3,"repeat":1}},
          {"id":"instant","type":"effect","effect":"add","target":"world","ref":"unused","value":1}],
          "edges":[{"from":"root","to":"clock","port":"next","mount":true},{"from":"clock","to":"instant","port":"next"}]}]}}}}
          """).getAsJsonObject();
        var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");String variable="functiontime:"+kind;
        studio.getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\""+variable+"\",\"domain\":\"world\",\"initial\":0}"));
        var board=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();board.addProperty("id","function-time-"+kind);var nodes=board.getAsJsonArray("nodes");var root=nodes.get(0).getAsJsonObject();root.addProperty("kind",kind);root.getAsJsonObject("props").addProperty("appearance",appearance);nodes.get(2).getAsJsonObject().addProperty("ref",variable);
        if(!kind.equals("item"))nodes.get(1).getAsJsonObject().add("players",JsonParser.parseString("{\"mode\":\"none\"}"));
        for(int i=0;i<2;i++){
            nodes.add(JsonParser.parseString("{\"id\":\"wait"+i+"\",\"type\":\"trigger\",\"event\":\"tick\",\"mounts\":{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":"+(5+i*4)+",\"exit\":\"continue\"},\"window\":{\"enabled\":true,\"startTick\":0,\"endTick\":1000}}}"));
            nodes.add(JsonParser.parseString("{\"id\":\"out"+i+"\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"world\",\"ref\":\""+variable+"\",\"value\":"+(i==0?10:100)+"}"));
            for(String[] link:List.of(new String[]{"clock","wait"+i},new String[]{"wait"+i,"out"+i}))board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+link[0]+"\",\"to\":\""+link[1]+"\",\"port\":\"next\"}"));
        }
        return doc;
    }
    @GameTest(template="empty",batch="function_timing",timeoutTicks=45)
    public static void one_capability_clock_three_sources_and_delayed_branches_survive_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();long oldDay=level.getDayTime();level.setDayTime(0);
        var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("function-time-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,a);var pos=h.absolutePos(new BlockPos(2,2,2));
        var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.setDayTime(oldDay);level.removeBlock(pos,false);pig.discard();offline.run();a.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,workspace);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(a.getUUID());
            ExternalContentDelivery.give(a,document("block"),"function-time-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"native placement");var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"actual block");
            var ed=document("entity");ExternalContentDelivery.give(a,ed,"function-time-entity");pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(ed,"function-time-entity").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"actual entity");
            a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ExternalContentDelivery.give(a,document("item"),"function-time-item");
            var world=mod.getHolderBridge().ofLevel(level);for(String kind:List.of("item","block","entity"))world.set(VariableId.parse("functiontime:"+kind),0);
            BlueprintFunctionRuntime.tick(level,a,a.getMainHandItem());h.onEachTick(()->{if(!done[0])BlueprintFunctionRuntime.tick(level,a,a.getMainHandItem());});
            h.runAfterDelay(6,()->{try{
                for(String kind:List.of("item","block","entity"))check(world.get(VariableId.parse("functiontime:"+kind))==1,kind+" only immediate sibling fired");
                check(BlueprintDeferredRuntime.rows().size()==6,"two independently timed branches on each source");level.setDayTime(12000);
                var saved=block.saveWithFullMetadata(level.registryAccess());BlueprintBlockRuntime.remove(block);block.loadWithComponents(saved,level.registryAccess());BlueprintBlockRuntime.observe(block);BlueprintEntityEvents.clear();CreatorWorkbenchService.start(server,workspace);
            }catch(Exception error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(18,()->{try{
                for(String kind:List.of("item","block","entity"))check(world.get(VariableId.parse("functiontime:"+kind))==111,kind+" once clock and both waits survived reload with closed window");
                check(BlueprintDeferredRuntime.rows().isEmpty(),"no duplicate waits");RealityMod.LOGGER.info("FUNCTION_TIMING_NATIVE_PASS item block entity, shared once cadence, independent siblings, closed window and reload");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

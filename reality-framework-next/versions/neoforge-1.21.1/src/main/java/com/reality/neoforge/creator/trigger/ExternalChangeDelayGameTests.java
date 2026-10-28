package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.core.holder.VariableChangeJournal;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.entity.BlueprintEntityRuntime;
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

@GameTestHolder("reality_change_delay_qa") @PrefixGameTestTemplate(false)
public final class ExternalChangeDelayGameTests {
    private static VariableId id(String kind){return VariableId.parse("changedelay:"+kind);}
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    static JsonObject document(String kind){
        String source=kind.equals("world")?"world":"self",appearance=kind.equals("entity")?"minecraft:pig":kind.equals("block")?"minecraft:stone":"minecraft:apple";
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"delay","name":"延迟数值连锁","nodes":[
          {"id":"root","type":"object","kind":"item","props":{}},
          {"id":"trigger","type":"trigger","event":"change","watchMode":"selected","watches":[],"players":{"mode":"none"},"mounts":{"timer":{"enabled":true,"mode":"delay","unit":"tick","ticks":10,"exit":"continue"}}},
          {"id":"out","type":"effect","effect":"add","target":"self","ref":"changedelay:item","value":1}],"edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"out","port":"next"}]}]}}}}
          """).getAsJsonObject();
        var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");var variable=new JsonObject();variable.addProperty("id",id(kind).toString());variable.addProperty("domain",kind);variable.addProperty("initial",0);studio.getAsJsonArray("variables").add(variable);
        var board=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();board.addProperty("id","delay-"+kind);
        var nodes=board.getAsJsonArray("nodes");var root=nodes.get(0).getAsJsonObject();root.addProperty("kind",kind);
        if(!kind.equals("block")&&!kind.equals("entity"))nodes.get(1).getAsJsonObject().remove("players");
        if(kind.equals("world")){board.addProperty("scope","world");board.addProperty("enabled",false);}else{root.getAsJsonObject("props").addProperty("appearance",appearance);var values=new JsonObject();values.addProperty(id(kind).toString(),0);(kind.equals("block")?root:board).add("values",values);}
        var watch=new JsonObject();watch.addProperty("source",source);watch.addProperty("ref",id(kind).toString());nodes.get(1).getAsJsonObject().getAsJsonArray("watches").add(watch);
        var effect=nodes.get(2).getAsJsonObject();effect.addProperty("target",source);effect.addProperty("ref",id(kind).toString());return doc;
    }
    @GameTest(template="empty",batch="change_delay",timeoutTicks=100)
    public static void delayed_object_and_global_changes_keep_one_causal_chain_across_reload(GameTestHelper h)throws Exception{
        exercise(h,false);
    }
    @GameTest(template="empty",batch="change_combination",timeoutTicks=100)
    public static void change_plus_clock_combinations_keep_original_lineage(GameTestHelper h)throws Exception{
        exercise(h,true);
    }
    private static JsonObject document(String kind,boolean combined){var doc=document(kind);if(combined){var trigger=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(1).getAsJsonObject();trigger.add("events",JsonParser.parseString("[\"change\",\"tick\"]"));trigger.addProperty("eventMode","all");trigger.addProperty("ticks",3);}return doc;}
    private static void exercise(GameTestHelper h,boolean combined)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var workspace=data.resolve("change-delay-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;var offline=ExternalEditorGameTests.onlineForTest(server,actor);CreatorWorkbenchService.start(server,workspace);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        var pos=h.absolutePos(new BlockPos(1,2,1));var pig=new Pig(EntityType.PIG,level);var world=mod.getHolderBridge().ofLevel(level);var original=world.getRaw(id("world"));
        Runnable cleanup=()->{ExternalRuleService.stop();level.removeBlock(pos,false);pig.discard();if(original.isPresent())world.set(id("world"),original.getAsDouble());else world.removeExplicit(id("world"));offline.run();actor.discard();CreatorWorkbenchService.start(server,data);};
        try{
            ExternalContentDelivery.give(actor,document("block",combined),"delay-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());actor.setPos(pos.getX()+2,pos.getY(),pos.getZ());
            check(actor.getMainHandItem().useOn(new UseOnContext(actor,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"actual block placed");var block=(BlueprintBlockEntity)level.getBlockEntity(pos);check(block!=null,"physical block exists");
            actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);var entityDoc=document("entity",combined);ExternalContentDelivery.give(actor,entityDoc,"delay-entity");var definition=ExternalContentCompiler.compile(entityDoc,"delay-entity").entity();pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,definition.id());pig.moveTo(pos.getCenter().add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"native entity added");
            actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);ExternalContentDelivery.give(actor,document("item",combined),"delay-item");var stack=actor.getMainHandItem();
            var global=ExternalRuleService.publish(actor,document("world",combined),"delay-world").get("id").getAsString();world.set(id("world"),0);ExternalRuleService.setEnabled("external:"+global,true);
            h.onEachTick(()->BlueprintFunctionRuntime.tick(level,actor,actor.getMainHandItem()));
            h.runAfterDelay(3,()->{try(var transaction=VariableChangeJournal.batch()){mod.getHolderBridge().ofItemStack(stack).set(id("item"),1);block.set(id("block"),1);mod.getHolderBridge().ofEntity(pig).set(id("entity"),1);world.set(id("world"),1);transaction.commit();}});
            h.runAfterDelay(7,()->{check(BlueprintDeferredRuntime.rows().size()==3,"item block entity each accepted one wait");check(BlueprintDeferredRuntime.rows().stream().allMatch(t->t.changeTrace()!=null),"all waits retain original causal IDs");CreatorWorkbenchService.start(server,workspace);});
            h.runAfterDelay(21,()->{check(mod.getHolderBridge().ofItemStack(stack).get(id("item"))==2&&block.get(id("block"))==2&&mod.getHolderBridge().ofEntity(pig).get(id("entity"))==2&&world.get(id("world"))==2,"delayed self loops execute once after service reload");check(BlueprintDeferredRuntime.rows().isEmpty(),"no newly invented loops remain");mod.getHolderBridge().ofItemStack(stack).add(id("item"),1);world.add(id("world"),1);});
            h.runAfterDelay(40,()->{try{check(mod.getHolderBridge().ofItemStack(stack).get(id("item"))==4&&world.get(id("world"))==4,"new independent changes start new lineages");check(block.get(id("block"))==2&&mod.getHolderBridge().ofEntity(pig).get(id("entity"))==2,"idle clock never restarts consumed changes");RealityMod.LOGGER.info("{} item/block/entity/global waits preserve causal bounds through reload; independent inputs remain valid",combined?"CHANGE_COMBINATION_NATIVE_PASS":"CHANGE_DELAY_NATIVE_PASS");h.succeed();}finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
    private ExternalChangeDelayGameTests(){}
}

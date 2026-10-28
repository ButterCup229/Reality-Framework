package com.reality.neoforge.creator.trigger;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.content.ExternalEntityEventGameTests;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** One P1 scene: four source kinds share coordinates, never event progress. */
@GameTestHolder("reality_range_combination_qa") @PrefixGameTestTemplate(false)
public final class ExternalRangeCombinationGameTests {
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static void configure(JsonObject t,BlockPos p,String subject,String...events){
        var list=new JsonArray();for(var e:events)list.add(e);t.add("events",list);t.addProperty("event",events[0]);t.addProperty("eventMode","all");t.addProperty("ticks",20);
        var region=new JsonObject();region.addProperty("subject",subject);region.addProperty("shape","box");region.addProperty("origin","fixed");region.addProperty("dimension","minecraft:overworld");
        region.addProperty("minX",p.getX()-1);region.addProperty("maxX",p.getX()+1);region.addProperty("minY",p.getY()-2);region.addProperty("maxY",p.getY()+3);region.addProperty("minZ",p.getZ()-1);region.addProperty("maxZ",p.getZ()+1);
        var mounts=JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"events\"},\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"ticks\":3,\"unit\":\"tick\",\"exit\":\"cancel\"}}").getAsJsonObject();mounts.getAsJsonObject("range").add("region",region);t.add("mounts",mounts);
    }
    private static JsonObject groundDocument(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[{"id":"spatialqa:ground","domain":"world","initial":0},{"id":"spatialqa:own","domain":"item","initial":8}],"canvas":{"boards":[
      {"id":"held","ownerId":"one","form":"held","name":"范围原件","values":{"spatialqa:own":8},"nodes":[{"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stick"}}],"edges":[]},
      {"id":"ground","ownerId":"one","form":"ground","name":"地面范围组合","nodes":[{"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:diamond"}},{"id":"use","type":"trigger","event":"tick"},
      {"id":"world","type":"effect","effect":"add","target":"world","ref":"spatialqa:ground","value":1},{"id":"own","type":"effect","effect":"add","target":"self","ref":"spatialqa:own","value":-1}],
      "edges":[{"from":"root","to":"use","port":"next"},{"from":"use","to":"world","port":"next"},{"from":"use","to":"own","port":"next"}]}]}}}}
      """).getAsJsonObject();}
    private static JsonObject ruleDocument(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[{"id":"spatialqa:global","domain":"world","initial":0}],"canvas":{"boards":[{"id":"global","name":"玩家范围往返","scope":"event","nodes":[{"id":"root","type":"object","kind":"world","props":{}},{"id":"use","type":"trigger","event":"enter_range"},{"id":"out","type":"effect","effect":"add","target":"world","ref":"spatialqa:global","value":1}],"edges":[{"from":"root","to":"use","port":"next"},{"from":"use","to":"out","port":"next"}]}]}}}}
      """).getAsJsonObject();}
    @GameTest(template="empty",batch="range_combinations",timeoutTicks=80)
    public static void crossings_clocks_and_original_waits_work_in_four_source_kinds(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();var qa=data.resolve("range-combinations-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var leave=ExternalEditorGameTests.onlineForTest(server,a,b);
        var pos=h.absolutePos(new BlockPos(2,2,2));var pig=new Pig(EntityType.PIG,level);var drop=new ItemEntity[1];var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);pig.discard();if(drop[0]!=null)drop[0].discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,qa);for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var bd=ExternalTimingIntegrationGameTests.blockDocument();var bt=ExternalEntityEventGameTests.node(bd,"use");configure(bt,pos,"target","interact","enter_range","tick");bt.add("players",JsonParser.parseString("{\"mode\":\"user\"}"));
            ExternalContentDelivery.give(a,bd,"timing-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+4,pos.getY(),pos.getZ());b.setPos(pos.getX()+5,pos.getY(),pos.getZ());
            check(a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction(),"native placement");
            var ed=ExternalEntityEventGameTests.document();ExternalEntityEventGameTests.event(ed,"use","interact","{\"mode\":\"user\"}","target","entityevent:player",1);ExternalEntityEventGameTests.output(ed,"use","world","world","entityevent:world",1);configure(ExternalEntityEventGameTests.node(ed,"use"),pos,"target","interact","leave_range");
            ExternalContentDelivery.give(a,ed,"entity-events");pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(ed,"entity-events").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);check(level.addFreshEntity(pig),"native entity");
            var gd=groundDocument();var gb=gd.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(1).getAsJsonObject();configure(gb.getAsJsonArray("nodes").get(1).getAsJsonObject(),pos,"self","enter_range","leave_range","tick");
            ExternalContentDelivery.give(a,gd,"held");check(a.drop(true),"native drop");drop[0]=level.getEntitiesOfClass(ItemEntity.class,a.getBoundingBox().inflate(5)).stream().filter(e->BlueprintItem.id(e.getItem()).isPresent()).findFirst().orElseThrow();drop[0].setNoGravity(true);drop[0].setDeltaMovement(Vec3.ZERO);drop[0].setPickUpDelay(200);drop[0].setPos(pos.getX()+6,pos.getY()+1,pos.getZ());a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            var rd=ruleDocument();configure(ExternalEntityEventGameTests.node(rd,"use"),pos,"actor","enter_range","leave_range");ExternalRuleService.publish(a,rd,"global");
            var world=mod.getHolderBridge().ofLevel(level);var blockWorld=VariableId.parse("timingqa:world");var entityWorld=VariableId.parse("entityevent:world");var groundWorld=VariableId.parse("spatialqa:ground");var ruleWorld=VariableId.parse("spatialqa:global");var personal=VariableId.parse("entityevent:player");
            for(var id:List.of(blockWorld,entityWorld,groundWorld,ruleWorld))world.set(id,0);for(var p:List.of(a,b))mod.getHolderBridge().ofPlayer(p).set(personal,0);
            level.getBlockState(pos).useWithoutItem(level,a,new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));
            h.runAfterDelay(4,()->{a.setPos(pos.getX(),pos.getY(),pos.getZ());drop[0].setPos(pos.getX(),pos.getY()+1,pos.getZ());});
            h.runAfterDelay(6,()->a.interactOn(pig,InteractionHand.MAIN_HAND));
            h.runAfterDelay(7,()->b.setPos(pos.getX(),pos.getY(),pos.getZ()));
            h.runAfterDelay(8,()->{a.setPos(pos.getX()+4,pos.getY(),pos.getZ());drop[0].setPos(pos.getX()+6,pos.getY()+1,pos.getZ());});
            h.runAfterDelay(9,()->b.setPos(pos.getX()+5,pos.getY(),pos.getZ()));
            h.runAfterDelay(15,()->{try{check(world.get(entityWorld)==1&&world.get(ruleWorld)==2,"range combinations complete per participant, outside waits do not cancel immediately");var stack=drop[0].getItem();drop[0].setItem(ItemStack.parseOptional(level.registryAccess(),(net.minecraft.nbt.CompoundTag)stack.save(level.registryAccess())));stack.setCount(0);CreatorWorkbenchService.start(server,qa);}catch(Throwable error){cleanup.run();throw new GameTestAssertException(error.toString());}});
            h.runAfterDelay(29,()->{try{
                check(world.get(blockWorld)==1,"only A supplied interaction and crossing before the clock");check(world.get(entityWorld)==1,"reload cannot manufacture another leave");
                check(world.get(ruleWorld)==2,"A and B keep separate global progress");check(world.get(groundWorld)==1,"ground crossing progress survives NBT replacement and completes on its original clock");
                check(mod.getHolderBridge().ofItemStack(drop[0].getItem()).get(VariableId.parse("spatialqa:own"))==7,"ground self output follows original item");
                check(mod.getHolderBridge().ofPlayer(a).get(personal)==1&&mod.getHolderBridge().ofPlayer(b).get(personal)==0,"B did not borrow A entity interaction");check(BlueprintDeferredRuntime.rows().isEmpty(),"no duplicate pending effects");
                RealityMod.LOGGER.info("RANGE_COMBINATION_NATIVE_PASS native held-to-ground drop, range entry/exit, block/entity/global per-player progress, neutral clocks, accepted outside waits, NBT and service reload");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

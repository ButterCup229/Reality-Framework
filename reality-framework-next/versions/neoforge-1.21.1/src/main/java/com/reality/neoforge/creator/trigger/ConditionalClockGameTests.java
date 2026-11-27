package com.reality.neoforge.creator.trigger;

import com.google.gson.*;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.entity.BlueprintEntityRuntime;
import com.reality.neoforge.item.blueprint.BlueprintFunctionRuntime;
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

@GameTestHolder("reality_conditional_clock_qa") @PrefixGameTestTemplate(false)
public final class ConditionalClockGameTests {
    static VariableId id(String key){return VariableId.parse("condclock:"+key);}
    static JsonObject document(String kind){
        String source=kind.equals("world")?"world":Set.of("block","entity").contains(kind)?"target":"actor";
        String domain=kind.equals("world")?"world":"player",gate=kind.equals("world")?"worldgate":"gate";
        String appearance=kind.equals("entity")?"minecraft:pig":kind.equals("block")?"minecraft:stone":"minecraft:stick";
        String players=Set.of("block","entity").contains(kind)?",\"players\":{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":8}}":"";
        var result=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"condclock:%s","domain":"%s","initial":0},{"id":"condclock:%s","domain":"%s","initial":0}],"canvas":{"boards":[{"id":"conditional-%s","name":"条件周期 %s","scope":"%s","nodes":[
          {"id":"root","type":"object","kind":"%s","props":{"appearance":"%s"}},
          {"id":"check","type":"check","mode":"all","priority":0,"conditions":[{"source":"%s","ref":"condclock:%s","op":">","right":"number","value":0}]},
          {"id":"clock","type":"trigger","event":"tick","ticks":20%s},
          {"id":"out","type":"effect","effect":"add","target":"%s","ref":"condclock:%s","value":1}],
          "edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"clock","port":"yes"},{"from":"clock","to":"out","port":"next"}]}]}}}}
          """.formatted(gate,domain,kind,domain,kind,kind,kind.equals("world")?"world":"event",kind,appearance,source,gate,players,source,kind)).getAsJsonObject();
        if(Set.of("player","world").contains(kind))result.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").get(0).getAsJsonObject().add("props",new JsonObject());
        return result;
    }
    @GameTest(template="empty",batch="conditional_clocks",timeoutTicks=110)
    public static void actual_player_world_item_block_entity_conditions_own_full_periods(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);b.admin=true;var leave=ExternalEditorGameTests.onlineForTest(server,a,b);
        var pos=h.absolutePos(new BlockPos(2,2,2));var pig=new Pig(EntityType.PIG,level);var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;level.removeBlock(pos,false);pig.discard();leave.run();a.discard();b.discard();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,data.resolve("conditional-clocks-"+UUID.randomUUID()));for(var p:List.of(a,b))mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            for(String kind:List.of("player","world")){String rule=ExternalRuleService.publish(a,document(kind),"conditional-"+kind).get("id").getAsString();ExternalRuleService.setEnabled("external:"+rule,true);}
            ExternalContentDelivery.give(a,document("block"),"conditional-block");level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());a.setPos(pos.getX()+2,pos.getY(),pos.getZ());b.setPos(pos.getX()+3,pos.getY(),pos.getZ());
            if(!a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(pos.below()),Direction.UP,pos.below(),false))).consumesAction())throw new GameTestAssertException("block placement");
            ExternalContentDelivery.give(a,document("entity"),"conditional-entity");a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            pig.getPersistentData().putUUID(BlueprintEntityRuntime.ID,ExternalContentCompiler.compile(document("entity"),"conditional-entity").entity().id());pig.moveTo(Vec3.atCenterOf(pos).add(0,0,2));pig.setNoAi(true);pig.setNoGravity(true);level.addFreshEntity(pig);
            for(var p:List.of(a,b))ExternalContentDelivery.give(p,document("item"),"conditional-item");
            var ah=mod.getHolderBridge().ofPlayer(a);var bh=mod.getHolderBridge().ofPlayer(b);var world=mod.getHolderBridge().ofLevel(level);
            for(var holder:List.of(ah,bh)){holder.set(id("gate"),0);for(String kind:List.of("player","item","block","entity"))holder.set(id(kind),0);}
            world.set(id("worldgate"),0);world.set(id("world"),0);long start=level.getGameTime();
            h.onEachTick(()->{if(done[0])return;try{
                long elapsed=level.getGameTime()-start;
                if(elapsed==7){ah.set(id("gate"),1);world.set(id("worldgate"),1);}
                if(elapsed==13)ah.set(id("gate"),2);
                if(elapsed==16)bh.set(id("gate"),1);
                for(var player:List.of(a,b))for(var stack:player.getInventory().items)if(!stack.isEmpty())BlueprintFunctionRuntime.tick(level,player,stack);
                for(String kind:List.of("player","item","block","entity")){
                    double av=ah.get(id(kind)),bv=bh.get(id(kind));
                    if(elapsed==25&&(av!=0||bv!=0))throw new GameTestAssertException(kind+" fired before full condition period: "+av+" / "+bv);
                    if(elapsed==30&&(av!=1||bv!=0))throw new GameTestAssertException(kind+" independent first deadline: "+av+" / "+bv);
                    if(elapsed==50&&(av!=1||bv!=1))throw new GameTestAssertException(kind+" false/reopen must restart full wait: "+av+" / "+bv);
                    if(elapsed==55&&(av!=2||bv!=1))throw new GameTestAssertException(kind+" restarted deadline: "+av+" / "+bv);
                }
                if(elapsed==30){if(world.get(id("world"))!=1)throw new GameTestAssertException("world condition clock");ah.set(id("gate"),0);world.set(id("worldgate"),0);}
                if(elapsed==32)ah.set(id("gate"),1);
                if(elapsed==55){RealityMod.LOGGER.info("CONDITIONAL_CLOCK_NATIVE_PASS player/world/item/block/entity, two recipients, 20 ticks after eligibility, true changes do not restart, close/reopen cancels");h.succeed();cleanup.run();}
            }catch(Throwable error){cleanup.run();throw error;}});
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

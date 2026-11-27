package com.reality.neoforge.creator.effect;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.item.blueprint.BlueprintPotionRuntime;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Real cloud hits establish recipients; conditional clocks may only continue those lanes. */
@GameTestHolder("reality_conditional_potion_clock_qa") @PrefixGameTestTemplate(false)
public final class ConditionalPotionClockGameTests {
    @GameTest(template="empty",batch="conditional_potion",timeoutTicks=80)
    public static void hit_targets_wait_independently_after_conditions_open(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var a=new ExternalEditorGameTests.Actor(level);var b=new ExternalEditorGameTests.Actor(level);var stranger=new ExternalEditorGameTests.Actor(level);
        var players=List.of(actor,a,b,stranger);var leave=ExternalEditorGameTests.onlineForTest(server,actor,a,b,stranger);var clouds=new ArrayList<AreaEffectCloud>();var done=new boolean[1];
        Runnable cleanup=()->{if(done[0])return;done[0]=true;clouds.forEach(Entity::discard);players.forEach(Entity::discard);leave.run();CreatorWorkbenchService.start(server,data);};
        try{
            CreatorWorkbenchService.start(server,data.resolve("conditional-potion-"+UUID.randomUUID()));for(var p:players)mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());
            var doc=ExternalPotionFlowGameTests.combination();var board=ExternalPotionFlowGameTests.board(doc);board.addProperty("id","conditional-potion");
            for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(n.get("id").getAsString().equals("wait")){n.remove("mounts");n.add("events",JsonParser.parseString("[\"potion_pulse\",\"tick\"]"));n.addProperty("eventMode","all");n.addProperty("ticks",20);}}
            board.add("edges",JsonParser.parseString("""
                [{"from":"root","to":"brew","port":"next","mount":true},{"from":"root","to":"check","port":"next"},{"from":"check","to":"wait","port":"yes"},
                {"from":"wait","to":"target","port":"next"},{"from":"wait","to":"actor","port":"next"},{"from":"wait","to":"world","port":"next"},{"from":"wait","to":"self","port":"next"}]
                """));
            ExternalContentDelivery.give(actor,doc,"conditional-potion");var bridge=mod.getHolderBridge();var p=VariableId.parse("potionqa:p");var w=VariableId.parse("potionqa:w");
            for(var who:players)bridge.ofPlayer(who).set(p,20);bridge.ofLevel(level).set(w,100);
            var center=h.absoluteVec(new Vec3(1,2,1));actor.setPos(center.add(10,0,0));a.setPos(center);b.setPos(center.add(1,0,0));stranger.setPos(center.add(12,0,0));for(var who:List.of(a,b,stranger))level.addNewPlayer(who);
            ExternalPotionGameTests.hit(ExternalPotionGameTests.throwPotion(level,actor),center);
            for(var e:level.getAllEntities())if(e instanceof AreaEffectCloud cloud&&!BlueprintPotionRuntime.payloadStack(cloud).isEmpty())clouds.add(cloud);
            if(clouds.size()!=1)throw new GameTestAssertException("one native cloud");
            bridge.ofPlayer(a).set(p,0);bridge.ofPlayer(b).set(p,0);stranger.setPos(center.add(1,0,0));long start=level.getGameTime();
            h.onEachTick(()->{if(done[0])return;try{
                long t=level.getGameTime()-start;if(t==7)bridge.ofPlayer(a).set(p,20);if(t==16)bridge.ofPlayer(b).set(p,20);
                double score=bridge.ofLevel(level).get(w);
                if(t==25&&score!=100||t==31&&score!=99||t==40&&score!=98)throw new GameTestAssertException("conditional potion deadline at "+t+": "+score);
                if(t==40){if(bridge.ofPlayer(stranger).get(p)!=20)throw new GameTestAssertException("clock invented a hit");RealityMod.LOGGER.info("CONDITIONAL_POTION_CLOCK_NATIVE_PASS real cloud, independent prerequisites/deadlines, no new target from timer");h.succeed();cleanup.run();}
            }catch(Throwable e){cleanup.run();throw e;}});
        }catch(Throwable e){cleanup.run();throw e;}
    }
}

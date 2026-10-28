package com.reality.neoforge.creator.trigger;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Dedicated new behavior only; no old chest/full-suite repetition. */
@GameTestHolder("reality_periodic_delay_qa") @PrefixGameTestTemplate(false)
public final class ExternalPeriodicDelayGameTests {
    @GameTest(template="empty",batch="single_periodic_delay",timeoutTicks=50)
    public static void physical_item_clock_waits_then_resumes_original_actor_and_exact_item(GameTestHelper h)throws Exception{
        long originalDay=h.getLevel().getDayTime();h.getLevel().setDayTime(0);
        var f=new ExternalDeferredIdentityGameTests.Fixture(h,document->{
            var b=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
            for(var n:b.getAsJsonArray("nodes")){var node=n.getAsJsonObject();if(!"trigger".equals(node.get("type").getAsString()))continue;
                node.addProperty("event","tick");node.addProperty("ticks",7);var mounts=node.getAsJsonObject("mounts");mounts.getAsJsonObject("timer").addProperty("ticks",11);
                mounts.add("window",JsonParser.parseString("{\"enabled\":true,\"startTick\":0,\"endTick\":1000}"));
            }
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"actor-status\",\"type\":\"effect\",\"effect\":\"status\",\"target\":\"actor\",\"text\":\"minecraft:strength\",\"value\":1,\"duration\":40,\"enabled\":true}"));
            for(var source:List.of("wait","parallel"))b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+source+"\",\"to\":\"actor-status\",\"port\":\"next\"}"));
        });
        var stopped=new boolean[1];var due=new long[1];var tasks=new ArrayList<UUID>();
        Runnable cleanup=()->{if(!stopped[0]){stopped[0]=true;h.getLevel().setDayTime(originalDay);f.close();}};
        try{
            BlueprintFunctionRuntime.tick(f.level,f.actor,f.source);
            h.onEachTick(()->{if(!stopped[0])for(var player:List.of(f.actor,f.other))if(!player.getMainHandItem().isEmpty())BlueprintFunctionRuntime.tick(f.level,player,player.getMainHandItem());});
            h.runAfterDelay(6,()->{check(BlueprintDeferredRuntime.rows().isEmpty(),"delay duration is not the source period");check(f.world()==0,"no immediate effect");});
            h.runAfterDelay(8,()->{
                check(BlueprintDeferredRuntime.rows().size()==2,"parallel direct clocks accepted one cohort");
                for(var row:BlueprintDeferredRuntime.rows()){check(row.due()-row.created()==11,"separate wait length");tasks.add(row.id());due[0]=row.due();}
                f.actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);f.other.setItemInHand(InteractionHand.MAIN_HAND,f.source);
            });
            h.runAfterDelay(15,()->{
                check(BlueprintDeferredRuntime.rows().size()==2&&BlueprintDeferredRuntime.rows().stream().allMatch(row->tasks.contains(row.id())&&row.due()==due[0]),"next pulse does not replace or multiply original waits");
                f.level.setDayTime(12000);BlueprintDeferredRuntime.stop();BlueprintDeferredRuntime.start(f.level.getServer(),f.queue);
            });
            h.runAfterDelay(23,()->{try{
                check(f.world()==1&&ExternalDeferredIdentityGameTests.value(f.other.getMainHandItem())==11,"shared outputs deduplicate and exact item follows B");
                check(f.actor.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)&&!f.other.hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST),"original A remains effect actor");
                check(BlueprintDeferredRuntime.rows().isEmpty(),"reloaded waits complete once even after daily gate closes");
                RealityMod.LOGGER.info("PHYSICAL_PERIODIC_DELAY_NATIVE_PASS independent cadence/duration, ignored intermediate pulse, source transfer, original actor, queue reload and closed window");h.succeed();
            }finally{cleanup.run();}});
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
    private static void check(boolean ok,String reason){if(!ok)throw new GameTestAssertException(reason);}
}

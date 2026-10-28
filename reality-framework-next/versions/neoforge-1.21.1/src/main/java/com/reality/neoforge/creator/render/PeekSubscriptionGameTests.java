package com.reality.neoforge.creator.render;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.reality.neoforge.peek.PeekSubscriptions;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import java.util.*;

@GameTestHolder("reality_building_cache_qa") @PrefixGameTestTemplate(false)
public final class PeekSubscriptionGameTests {
    @GameTest(template="empty",timeoutTicks=60)
    public static void subscription_flood_is_rejected_before_main_queue(GameTestHelper h){
        var actors=new ArrayList<ExternalEditorGameTests.Actor>();var releases=new ArrayList<Runnable>();
        try{
            for(int i=0;i<100;i++){
                var actor=new ExternalEditorGameTests.Actor(h.getLevel());actors.add(actor);
                PeekSubscriptions.login(new PlayerEvent.PlayerLoggedInEvent(actor));int count=0;
                for(int n=0;n<100;n++){var release=PeekSubscriptions.admit(actor);if(release!=null){count++;releases.add(release);}}
                if(count>2)throw new GameTestAssertException("More than two queued subscription requests per player");
            }
            if(releases.isEmpty()||releases.size()>64)throw new GameTestAssertException("Global ingress bound failed");
            releases.forEach(Runnable::run);releases.forEach(Runnable::run);
            for(var actor:actors){PeekSubscriptions.logout(new PlayerEvent.PlayerLoggedOutEvent(actor));if(PeekSubscriptions.admit(actor)!=null)throw new GameTestAssertException("Disconnected player admitted");}
            RealityMod.LOGGER.info("PEEK_SUBSCRIPTION_ADMISSION_PASS players=100 requests=10000 admitted={} max_per_player=2 logout=true idempotent_release=true",releases.size());h.succeed();
        }finally{releases.forEach(Runnable::run);actors.forEach(actor->{PeekSubscriptions.logout(new PlayerEvent.PlayerLoggedOutEvent(actor));actor.discard();});}
    }
}

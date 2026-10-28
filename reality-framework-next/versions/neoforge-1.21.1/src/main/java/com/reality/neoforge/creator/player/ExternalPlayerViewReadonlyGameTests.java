package com.reality.neoforge.creator.player;

import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.core.holder.AutoBindingDefinition;
import com.reality.core.holder.HolderType;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_player_view_readonly_qa") @PrefixGameTestTemplate(false)
public final class ExternalPlayerViewReadonlyGameTests {
    private static void check(boolean condition,String message){if(!condition)throw new GameTestAssertException(message);}
    @GameTest(template="empty",batch="player_view_readonly",timeoutTicks=35)
    public static void viewing_does_not_grant_auto_bound_values_or_materialize_missing_player_state(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var data=mod.getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;var b=new ExternalEditorGameTests.Actor(level);var missing=new ExternalEditorGameTests.Actor(level);var offline=ExternalEditorGameTests.onlineForTest(server,a,b,missing);
        String tag="view-readonly-"+UUID.randomUUID();var sight=VariableId.parse("playerviewqa:sight");var san=VariableId.parse("playerviewqa:san");
        try{
            ExternalRuleService.start(server,data.resolve(tag));ExternalRuleService.publish(a,ExternalPlayerViewGameTests.document(),"player-view-qa");
            var states=mod.getPlayerStateManager().getPlayerStateService();var own=states.getOrCreate(a.getUUID());var target=states.getOrCreate(b.getUUID());var registry=mod.getPlayerStateManager().getVariableRegistry();
            a.addTag(tag);b.addTag(tag);missing.addTag(tag);var holders=mod.getVariableHolderService();
            holders.registerAutoBinding(new AutoBindingDefinition(HolderType.PLAYER,tag,sight,1,0,100));holders.registerAutoBinding(new AutoBindingDefinition(HolderType.PLAYER,tag,san,20,0,100));
            own.markClean();target.markClean();
            check(PlayerViewTracker.project(a,b).isEmpty()&&PlayerViewTracker.project(a,missing).isEmpty()&&PlayerViewTracker.project(missing,b).isEmpty(),"missing inputs never select a display or load a player state");
            check(!own.has(sight)&&!own.has(san)&&!target.has(sight)&&!target.has(san)&&states.get(missing.getUUID()).isEmpty(),"display does not apply matching automatic bindings");
            check(!own.isDirty()&&!target.isDirty()&&holders.getHolder(HolderType.PLAYER,a.getStringUUID())==null&&holders.getHolder(HolderType.PLAYER,b.getStringUUID())==null,"projection does not dirty player data or register holder wrappers");
            own.set(registry.find(sight).orElseThrow(),1);target.set(registry.find(san).orElseThrow(),20);own.markClean();target.markClean();
            var expected=PlayerViewTracker.project(a,b);check(expected.size()==2&&expected.stream().anyMatch(e->e.kind().equals("glow")&&e.color()==0xff0000)&&expected.stream().anyMatch(e->e.kind().equals("value")&&e.value()==20),"explicitly bound values still produce authorized glow and value");
            long count=PlayerViewTracker.evaluations();for(int i=0;i<1000;i++)check(PlayerViewTracker.project(a,b).equals(expected),"stable read result");
            check(PlayerViewTracker.evaluations()==count&&!own.isDirty()&&!target.isDirty()&&!own.has(san)&&!target.has(sight),"1000 repeated views reuse results without accidental grants/writes");
            own.remove(sight);check(PlayerViewTracker.project(a,b).isEmpty()&&!own.has(sight),"removing observer capability remains effective despite matching auto-binding policy");
            own.set(registry.find(sight).orElseThrow(),1);target.remove(san);check(PlayerViewTracker.project(a,b).isEmpty()&&!target.has(san),"removed target value is not silently restored by being observed");
            var actual=mod.getHolderBridge().ofPlayer(b);check(actual.getRaw(san).orElseThrow()==20&&actual.getRaw(sight).orElseThrow()==1,"explicit holder registration still applies authored auto-binding policy");
            check(PlayerViewTracker.project(a,b).size()==2,"real binding change invalidates display cache");
            RealityMod.LOGGER.info("PLAYER_VIEW_READONLY_PASS no auto-grant, no holder registration, no absent state materialization; explicit removal preserved; 1000 cached pure reads; normal binding unchanged");h.succeed();
        }finally{
            for(var p:List.of(a,b,missing)){p.removeTag(tag);PlayerViewTracker.logout(new PlayerEvent.PlayerLoggedOutEvent(p));p.discard();}
            offline.run();ExternalRuleService.start(server,data);
        }
    }
}

package com.reality.common.creator.player;

import com.reality.common.creator.authoring.ExternalPlayerInventoryCompiler;
import com.reality.common.creator.authoring.ExternalPlayerInventoryCompilerTest;
import com.reality.common.creator.authoring.ExternalPlayerRuleCompiler;
import com.reality.common.creator.rule.ExternalPlayerRuleCompilerTest;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.player.PlayerIdentity;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalPlayerViewCompilerTest.*;

class PlayerIdentityLockTest {
    @TempDir Path folder;
    @Test void usernamesUuidsAndInvalidSelectors() {
        UUID x=UUID.randomUUID(),y=UUID.randomUUID();
        assertTrue(PlayerIdentity.matches("",null,null));
        assertTrue(PlayerIdentity.matches("PlayerX",x,"playerx"));
        assertFalse(PlayerIdentity.matches("PlayerX",y,"PlayerY"));
        assertFalse(PlayerIdentity.matches("PlayerX",null,"PlayerX"));
        String compact=x.toString().replace("-","");
        assertEquals(x.toString(),PlayerIdentity.normalize(compact.toUpperCase(Locale.ROOT)));
        assertTrue(PlayerIdentity.matches(PlayerIdentity.normalize(compact),x,"renamed"));
        for(String bad:List.of("@a","Player X","https://skin","1-1-1-1-1","A".repeat(37)))
            assertThrows(IllegalArgumentException.class,()->PlayerIdentity.normalize(bad));
    }
    @Test void mixedActualDisplayBehaviorAndReloadRetainTheSameLock()throws Exception {
        var d=ExternalPlayerRuleCompilerTest.mixed();node(d,"root").addProperty("playerId","PlayerX");
        board(d).getAsJsonArray("nodes").add(JsonParser.parseString("""
            {"id":"deny","type":"effect","effect":"behavior","target":"actor","behaviorAction":"jump","behaviorDecision":"deny"}
            """));ExternalPlayerRuleCompilerTest.edge(d,"root","deny");
        node(d,"skin").addProperty("skinSource","fixed_player");node(d,"skin").addProperty("skinPlayer","PlayerY");
        var original=d.deepCopy();var r=ExternalPlayerRuleCompiler.compile(d,"sight");
        assertEquals(original,d);assertEquals("PlayerX",r.rule().playerId());assertEquals("PlayerX",r.view().playerId());assertEquals("PlayerX",r.behavior().playerId());
        var skin=ExternalPlayerRuleCompilerTest.effects(r.rule()).stream().map(CanvasEventProgram.Effect::displayAction).filter(Objects::nonNull).findFirst().orElseThrow();
        assertEquals("PlayerY",skin.display().skin().playerId());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(33,0,List.of(r.rule()),List.of(r.view()),List.of(r.behavior())));
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,0,List.of(r.rule()),List.of(r.view().forPlayer("PlayerY")),List.of(r.behavior())));
        var store=new ExternalRuleStore(folder);store.save(r.rule(),r.view(),r.behavior());
        var loaded=new ExternalRuleStore(folder).catalog();
        assertEquals("PlayerX",loaded.rules().getFirst().enabled(false).generation(9).playerId());
        assertEquals("PlayerX",loaded.views().getFirst().enabled(false).playerId());
        assertEquals("PlayerX",loaded.behaviors().getFirst().enabled(false).playerId());
    }
    @Test void standaloneSkinSubcardAndInventoryHaveSeparateTargetAndSource() {
        var d=document();node(d,"root").addProperty("playerId","PlayerX");
        var p=node(d,"root").getAsJsonObject("props");p.addProperty("skinSource","fixed_player");p.addProperty("skinPlayer","PlayerY");
        var v=ExternalPlayerRuleCompiler.compile(d,"sight").view();
        assertEquals("PlayerX",v.playerId());assertEquals("PlayerY",v.nodes().getFirst().display().skin().playerId());
        var inv=ExternalPlayerInventoryCompilerTest.document();
        ExternalPlayerInventoryCompilerTest.board(inv).getAsJsonArray("nodes").get(0).getAsJsonObject().addProperty("playerId","PlayerX");
        assertEquals("PlayerX",ExternalPlayerInventoryCompiler.compile(inv,"inventory-qa").inventory().enabled(false).playerId());
    }
    @Test void ordinaryAndMultiEntryCompilersKeepLockWithoutVisualOutputs() {
        for(boolean multiple:List.of(false,true)){
            var d=ExternalPlayerRuleCompilerTest.mixed();var b=board(d);
            b.getAsJsonArray("nodes").asList().removeIf(n->!Set.of("root","eat","add").contains(n.getAsJsonObject().get("id").getAsString()));
            b.getAsJsonArray("edges").asList().removeIf(e->!Set.of("eat","add").contains(e.getAsJsonObject().get("to").getAsString()));
            node(d,"root").addProperty("playerId","PlayerX");
            if(multiple){b.getAsJsonArray("nodes").add(JsonParser.parseString(""" 
                {"id":"tick","type":"trigger","event":"tick","ticks":20}
                """));ExternalPlayerRuleCompilerTest.edge(d,"root","tick");ExternalPlayerRuleCompilerTest.edge(d,"tick","add");}
            var r=ExternalRuleCompiler.compile(d,"sight").rule();assertEquals("PlayerX",r.playerId());assertEquals(multiple,r.flow()!=null);
        }
    }
    @Test void invalidFixedSourceIsRejectedRatherThanRandomized() {
        var d=document();var p=node(d,"root").getAsJsonObject("props");p.addProperty("skinSource","fixed_player");
        assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight"));
        p.addProperty("skinPlayer","PlayerY");assertNotNull(ExternalPlayerRuleCompiler.compile(d,"sight").view());
        p.addProperty("ysmModel","fox");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight"));
        assertThrows(IllegalArgumentException.class,()->new CanvasPlayerView.Skin(true,true,"keep",null,null,null,"PlayerY"));
        node(d,"root").addProperty("playerId",42);assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(d,"sight"));
    }
}

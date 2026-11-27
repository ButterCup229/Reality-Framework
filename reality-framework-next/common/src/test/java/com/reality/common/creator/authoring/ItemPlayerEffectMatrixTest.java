package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.common.creator.schema.CreatorJson;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

/** Cross-check every player-facing effect family through real physical-item event compilation. */
class ItemPlayerEffectMatrixTest {
    static JsonObject draft(String event,JsonObject effect){
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"matrix:score","domain":"player","initial":0}],"canvas":{"boards":[{"id":"matrix","name":"物品玩家效果矩阵","nodes":[
          {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple"}},
          {"id":"input","type":"trigger","event":"use"}],"edges":[{"from":"root","to":"input","port":"next"},{"from":"input","to":"out","port":"next"}]}]}}}}
          """).getAsJsonObject();
        var b=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        b.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("event",event);b.getAsJsonArray("nodes").add(effect.deepCopy());return doc;
    }
    static JsonObject output(String kind){
        var n=new JsonObject();n.addProperty("id","out");n.addProperty("type","effect");n.addProperty("effect",kind);n.addProperty("target","actor");n.addProperty("ref","matrix:score");n.addProperty("value",1);n.addProperty("enabled",true);n.addProperty("text","minecraft:poison");n.addProperty("duration",40);n.addProperty("grantKey","matrix");
        n.addProperty("behaviorMode","timed");n.addProperty("behaviorAction","sprint");n.addProperty("behaviorDecision","deny");n.addProperty("behaviorTicks",40);
        n.addProperty("inventoryProfile","qa:event");n.addProperty("skinSource","fixed_player");n.addProperty("skinPlayer","Alice");n.addProperty("displayTicks",40);n.addProperty("color","#ff3344");
        n.addProperty("voiceMode","timed");n.addProperty("voiceSend","deny");n.addProperty("screenMode","timed");n.addProperty("screenType","vignette");
        if(Set.of("audio","bgm","video","image").contains(kind)){n.addProperty("mediaResource","reality:media/"+"a".repeat(64)+".rfm");n.addProperty("mediaHash","a".repeat(64));}
        if(kind.equals("attribute")){n.addProperty("attribute","armor");n.addProperty("attributeMode","add");n.addProperty("attributeDurationMode","timed");}
        return n;
    }
    @TestFactory Stream<DynamicTest> playerEffectFamiliesSurviveAllItemEventStages(){
        var kinds=List.of("add","set","grant","remove","revoke","buff","status","damage","heal","native_value","attribute","behavior","inventory","glow","value","appearance","audio","bgm","video","image","media_control","screen","voice");
        return List.of("use","eat","pickup","attack","drop","jump").stream().flatMap(event->kinds.stream().map(kind->DynamicTest.dynamicTest(event+" -> "+kind,()->{
            var d=draft(event,output(kind));var unchanged=d.deepCopy();var item=ExternalContentCompiler.compile(d,"matrix").item();assertEquals(unchanged,d);
            var p=item.events().getFirst();assertEquals(ExternalFunctions.event(event),p.event());var effects=p.evaluate(new ExternalCanvasCompilerTest.Context());assertEquals(1,effects.size());var effect=effects.getFirst();
            assertTrue(Set.of(com.reality.core.creator.graph.StudioDataInput.Role.ACTOR,com.reality.core.creator.graph.StudioDataInput.Role.DEFAULT).contains(effect.subject().role()),"effect resolves only the real actor");
            assertEquals(effect.inventoryAction(),p.semanticNodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow().inventoryAction());
            if(effect.inventoryAction()!=null)assertEquals(item.id(),effect.inventoryAction().source());
            if(effect.displayAction()!=null)assertEquals(item.id(),effect.displayAction().rule());
            if(effect.behaviorAction()!=null)assertEquals(item.id(),effect.behaviorAction().rule());
            if(effect.inventoryAction()!=null||effect.displayAction()!=null||effect.behaviorAction()!=null){
                var hash=com.reality.common.creator.content.ItemDefinitionSnapshotStore.fingerprint(item);
                assertThrows(IllegalArgumentException.class,()->new com.reality.common.creator.content.ItemDefinitionSnapshotStore.Entry(23,hash,item.id(),item));
                assertDoesNotThrow(()->new com.reality.common.creator.content.ItemDefinitionSnapshotStore.Entry(com.reality.common.creator.content.ItemDefinitionSnapshotStore.FORMAT,hash,item.id(),item));
            }
            assertEquals(item,CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        })));
    }
}

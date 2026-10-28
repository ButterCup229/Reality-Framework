package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.schema.ExternalStatusPresentation;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.effect.CanvasStatusPresentation;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.common.storage.*;
import com.reality.common.playerstate.PlayerVariableState;
import com.reality.common.variable.DefaultVariableRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class StatusPresentationTest {
    @TempDir Path directory;
    private static final CanvasStatusPresentation P=new CanvasStatusPresentation(true,"肾上腺素","交互速度提高\n仅本人可见","item:minecraft:redstone");
    private static final VariableId X=VariableId.parse("statusdisplay:x");
    private static VariableDefinition def(){return new VariableDefinition(X,"展示测试",VariableType.FLOAT,0,100,0,"",VariableDomain.PLAYER,false,false);}
    @Test void strictCodecDefaultsHiddenAndRejectsUrlsOrUnknownFields(){
        assertNull(ExternalStatusPresentation.read(new JsonObject()));
        assertEquals(P,ExternalStatusPresentation.parse(ExternalStatusPresentation.json(P)));
        for(String value:List.of("{\"visible\":\"true\"}","{\"visible\":true,\"name\":5}","{\"visible\":true,\"who\":\"other\"}","{\"icon\":\"https://private/icon.png\"}"))assertThrows(IllegalArgumentException.class,()->ExternalStatusPresentation.parse(JsonParser.parseString(value)));
    }
    @Test void authoredNumericAndNativeStatesRoundTripWithPresentation(){
        var doc=ExternalDirectTriggerTest.document();var n=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"effect");
        n.addProperty("effect","buff");n.addProperty("text","statusdisplay:buff");n.addProperty("duration",40);n.addProperty("enabled",true);n.add("presentation",ExternalStatusPresentation.json(P));
        var item=ExternalDirectTriggerTest.item(doc);var effect=item.events().getFirst().nodes().stream().map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).findFirst().orElseThrow();assertEquals(P,effect.status().presentation());
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        var nativeStatus=new CanvasEventProgram.NativeStatus("minecraft:speed",40,2,true,P);
        assertEquals(nativeStatus,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(nativeStatus),CanvasEventProgram.NativeStatus.class));
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(new CanvasEventProgram.NativeStatus("minecraft:speed",40,1,true)).contains("presentation"));
    }
    @Test void numericPlanRestoreAndPlayerFilePreserveMetadataWithoutChangingBase()throws Exception{
        var holder=SimpleVariableHolder.player("a");holder.set(X,10);holder.clock(()->100);
        var status=new CanvasEventProgram.Status("statusdisplay:buff",40,true,P);
        var effect=new CanvasEventProgram.Effect("buff",VariableDomain.PLAYER,X.toString(),5,0,null,null,null,status);
        var engine=new CanvasEffectEngine();var writes=engine.planEffects(List.of(effect),Map.of(VariableDomain.PLAYER,holder),id->Optional.of(def()));
        engine.apply(writes);assertEquals(15,holder.get(X));assertEquals(10,holder.getRaw(X).orElseThrow());assertEquals(P,holder.modifiers().getFirst().presentation());
        var registry=new DefaultVariableRegistry();registry.register(def());var state=new PlayerVariableState(UUID.randomUUID());state.set(def(),10);state.modifiers(holder.modifiers());
        var storage=new JsonPlayerStateStorage(directory);storage.save(state);var loaded=storage.load(state.getPlayerId(),registry);assertEquals(holder.modifiers(),loaded.modifiers());
        engine.restore(writes);assertEquals(10,holder.get(X));assertTrue(holder.modifiers().isEmpty());
    }
    @Test void cosmeticDifferencesDoNotCreateNewNumericConflicts(){
        var holder=SimpleVariableHolder.player("a");holder.set(X,10);
        var a=new CanvasEventProgram.Effect("buff",VariableDomain.PLAYER,X.toString(),5,0,null,null,null,new CanvasEventProgram.Status("statusdisplay:buff",40,true,P));
        var b=new CanvasEventProgram.Effect("buff",VariableDomain.PLAYER,X.toString(),5,0,null,null,null,new CanvasEventProgram.Status("statusdisplay:buff",40,true,new CanvasStatusPresentation(false,"隐藏","","")));
        var engine=new CanvasEffectEngine();engine.apply(engine.planEffects(List.of(a,b),Map.of(VariableDomain.PLAYER,holder),id->Optional.of(def())));assertEquals(15,holder.get(X));assertEquals(1,holder.modifiers().size());
    }
    @Test void legacyTemporaryModifierStorageRemainsReadableAndNewMetadataRoundTrips(){
        var legacy=new TemporaryModifier("statusdisplay:old",X.toString(),2,200);var json=new JsonObject();TemporaryModifierJson.write(json,List.of(legacy));assertFalse(json.toString().contains("presentation"));assertEquals(List.of(legacy),TemporaryModifierJson.read(json));
        var source=new RuleEffectSource(UUID.randomUUID(),3);var current=new TemporaryModifier("statusdisplay:new",X.toString(),2,200,source,P);json=new JsonObject();TemporaryModifierJson.write(json,List.of(current));assertEquals(List.of(current),TemporaryModifierJson.read(json));
    }
}

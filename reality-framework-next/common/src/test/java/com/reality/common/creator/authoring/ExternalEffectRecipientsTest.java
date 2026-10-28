package com.reality.common.creator.authoring;

import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.schema.PlayerRecipientsSchema;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.rule.ExternalRule;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalEffectRecipientsTest {
    static JsonObject doc(String kind){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[],"canvas":{"boards":[{"id":"recipients","name":"效果接收者","scope":"event","nodes":[
        {"id":"root","type":"object","kind":"KIND","props":PROPS},
        {"id":"trigger","type":"trigger","event":"EVENT"},
        {"id":"out","type":"effect","effect":"native_value","nativeOperation":"food_add","target":"actor","value":-1,"recipients":{"mode":"all","players":[],"excluded":["Alice"]}}],
        "edges":[{"from":"root","to":"trigger","port":"next"},{"from":"trigger","to":"out","port":"next"}]}]}}}}
        """.replace("KIND",kind).replace("EVENT",kind.equals("entity")?"interact":"use_air").replace("PROPS",kind.equals("item")?"{\"appearance\":\"minecraft:paper\"}":kind.equals("entity")?"{\"appearance\":\"minecraft:pig\"}":"{}")).getAsJsonObject();}
    static JsonObject board(JsonObject d){return ExternalDirectTriggerTest.board(d);}
    @Test void itemCompilationEvaluationAndSnapshotRoundTripPreserveSelection(){
        var d=doc("item");var item=ExternalContentCompiler.compile(d,"recipients").item();
        var p=item.events().getFirst();var effects=p.evaluate(new ExternalCanvasCompilerTest.Context());
        assertEquals(1,effects.size());assertEquals("all",effects.getFirst().recipients().mode());
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(48,List.of(item)));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)));
        var hash=ItemDefinitionSnapshotStore.fingerprint(item);
        assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(21,hash,item.id(),item));
        assertDoesNotThrow(()->new ItemDefinitionSnapshotStore.Entry(ItemDefinitionSnapshotStore.FORMAT,hash,item.id(),item));
    }
    @Test void globalRuleCompilationAndCatalogDoNotDropSelection(){
        var rule=ExternalRuleCompiler.compile(doc("player"),"recipients").rule();
        assertTrue(rule.eventPrograms().stream().anyMatch(PlayerRecipientsSchema::program));
        assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(39,1,List.of(rule)));
        assertDoesNotThrow(()->new ExternalRuleStore.Catalog(ExternalRuleStore.FORMAT,1,List.of(rule)));
    }
    @Test void entityAndPlacedBlockPreserveRecipients(){
        var entity=ExternalContentCompiler.compile(doc("entity"),"recipients").entity();
        assertTrue(PlayerRecipientsSchema.entity(entity));assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityBlueprint.class));
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(24,List.of(entity)));
        var d=ExternalBlockEventTest.document();var t=ExternalBlockEventTest.node(d,"change");t.addProperty("event","interact");t.remove("watches");t.add("players",JsonParser.parseString("{\"mode\":\"user\"}"));
        var n=ExternalBlockEventTest.node(d,"effect");n.addProperty("effect","native_value");n.addProperty("nativeOperation","food_add");n.addProperty("target","actor");n.add("recipients",JsonParser.parseString("{\"mode\":\"all\"}"));
        var block=ExternalBlockEventTest.block(d);assertTrue(PlayerRecipientsSchema.block(block));
        assertEquals(block,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(block),BlockBlueprint.class));
    }
    @Test void malformedRecipientsCannotBeSilentlyIgnored(){
        for(String invalid:List.of("null","[]","{\"mode\":\"named\",\"players\":[]}","{\"mode\":\"all\",\"excluded\":[\"@a\"]}","{\"mode\":\"all\",\"typo\":true}")){
            var d=doc("item");ExternalDirectTriggerTest.node(board(d),"out").add("recipients",JsonParser.parseString(invalid));
            assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(d,"recipients"));
        }
        var n=JsonParser.parseString("{\"type\":\"effect\",\"effect\":\"world\",\"recipients\":{\"mode\":\"all\"}}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class,()->ExternalWorldFunctions.node(n,Map.of(),new HashSet<>()));
    }
}

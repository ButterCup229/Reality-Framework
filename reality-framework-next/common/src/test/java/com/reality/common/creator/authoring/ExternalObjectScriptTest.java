package com.reality.common.creator.authoring;

import com.reality.common.creator.content.BlockAuthoringSourceStore;
import com.reality.common.creator.content.BlockInstanceOverrideStore;
import com.reality.common.creator.content.EntityAuthoringSourceStore;
import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.EntityInstanceOverrideStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionProjection;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.common.creator.script.PhysicalScriptPrograms;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;

import com.google.gson.*;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalObjectScriptTest {
    static JsonObject document(String kind){
        var d=ExternalPhysicalScriptTest.document();var b=ExternalPhysicalScriptTest.board(d);b.remove("form");
        var nodes=b.getAsJsonArray("nodes");var root=nodes.get(0).getAsJsonObject();root.addProperty("kind",kind);root.getAsJsonObject("props").addProperty("appearance",kind.equals("block")?"minecraft:stone":"minecraft:pig");
        var t=nodes.get(1).getAsJsonObject();t.addProperty("type","trigger");t.addProperty("event","interact");t.remove("ability");t.remove("params");t.remove("parentId");t.add("players",JsonParser.parseString("{\"mode\":\"user\"}"));b.getAsJsonArray("edges").get(0).getAsJsonObject().remove("mount");
        d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").get(2).getAsJsonObject().addProperty("domain",kind);return d;
    }
    static ExternalContentCompiler.Product compile(JsonObject d){return ExternalPhysicalScriptTest.compile(d);}
    static JsonObject node(JsonObject d,String id){return ExternalPhysicalScriptTest.node(d,id);}
    @Test void bothPhysicalDomainsCompileRoundTripAndKeepSourcePrivate(){
        for(var kind:List.of("block","entity")){var d=document(kind);var before=d.deepCopy();var p=compile(d);assertEquals(before,d);
            var script=PhysicalScriptPrograms.scripts(p).getFirst();assertEquals(kind.equals("block")?VariableDomain.BLOCK:VariableDomain.ENTITY,script.permissions("self").variables().get("physical:charge").domain());
            var program=PhysicalScriptPrograms.programs(p).getFirst();assertFalse(program.evaluatePlan(empty()).scripts().isEmpty());assertThrows(IllegalStateException.class,()->program.evaluate(empty()));
            if(p.item()!=null){assertEquals(p.item(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p.item()),ItemBlueprint.class));assertTrue(ItemDefinitionProjection.isPublic(ItemDefinitionProjection.create(p.item())));}
            else assertEquals(p.entity(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p.entity()),EntityBlueprint.class));
        }
    }
    @Test void oldStorageRejectsNewPhysicalCodeButInheritanceTombstonesSurvive(){
        var b=compile(document("block"));var flow=b.item().placements().values().iterator().next();
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(40,List.of(b.item())));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(b.item())));
        var bl=new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",0,b.id(),flow.id());
        assertThrows(IllegalArgumentException.class,()->new BlockInstanceOverrideStore.Entry(12,bl,1,flow));assertDoesNotThrow(()->new BlockInstanceOverrideStore.Entry(12,bl,1,null));
        assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(18,ItemDefinitionSnapshotStore.fingerprint(b.item()),b.id(),b.item()));
        var e=compile(document("entity"));var el=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),e.id());
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(17,List.of(e.entity())));assertDoesNotThrow(()->new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT,List.of(e.entity())));
        assertThrows(IllegalArgumentException.class,()->new EntityInstanceOverrideStore.Entry(12,el,1,e.entity()));assertDoesNotThrow(()->new EntityInstanceOverrideStore.Entry(12,el,1,null));
    }
    @Test void privateAuthorSourcesRecompileTheExactBlockAndEntityCode(){
        var d=document("block");var p=compile(d);var flow=p.item().placements().values().iterator().next();var block=BlockAuthoringSourceStore.create(p.id(),d,"physical-code",flow,Map.of());
        assertEquals(block,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(block),BlockAuthoringSourceStore.Source.class));
        var e=document("entity");var ep=compile(e);var entity=EntityAuthoringSourceStore.create(ep.id(),e,"physical-code",ep.entity(),Map.of());
        assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityAuthoringSourceStore.Source.class));
    }
    @Test void automaticStatusOnlyRolesCannotInventActorsOrRecipients(){
        for(String kind:List.of("block","entity")){
            var d=document(kind);var t=node(d,"use");t.addProperty("event","tick");t.addProperty("ticks",20);t.add("players",JsonParser.parseString("{\"mode\":\"none\"}"));node(d,"out").addProperty("target","world");node(d,"out").addProperty("ref","physical:world");
            var rights=node(d,"code").getAsJsonObject("permissions");rights.remove("actor");assertDoesNotThrow(()->compile(d));
            rights.add("actor",JsonParser.parseString("{\"nativeStatuses\":[\"minecraft:glowing\"]}"));assertThrows(IllegalArgumentException.class,()->compile(d));rights.remove("actor");
            rights.add("target",JsonParser.parseString("{\"nativeStatuses\":[\"minecraft:glowing\"]}"));assertThrows(IllegalArgumentException.class,()->compile(d));
            t.add("players",JsonParser.parseString("{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":8}}"));assertDoesNotThrow(()->compile(d));
            rights.add("observer",new JsonObject());assertThrows(IllegalArgumentException.class,()->compile(d));
        }
    }
    @Test void delayedCombinationAndSustainedObjectPlansRetainScripts(){
        for(String kind:List.of("block","entity")){
            var d=document(kind);var t=node(d,"use");t.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":5,\"exit\":\"continue\"}}"));assertNotNull(PhysicalScriptPrograms.programs(compile(d)).getFirst().delay());
            t.remove("mounts");t.addProperty("eventMode","all");t.add("events",JsonParser.parseString("[\"interact\",\"tick\"]"));node(d,"code").getAsJsonObject("permissions").remove("actor");node(d,"out").addProperty("target","world");node(d,"out").addProperty("ref","physical:world");assertNotNull(PhysicalScriptPrograms.programs(compile(d)).getFirst().combination());
            t.remove("events");t.remove("eventMode");t.addProperty("event","sustain");t.add("players",JsonParser.parseString("{\"mode\":\"none\"}"));var out=node(d,"out");out.addProperty("effect","buff");out.addProperty("text","physical:field");out.addProperty("duration",20);out.addProperty("enabled",true);assertEquals(1,PhysicalScriptPrograms.scripts(compile(d)).size());
        }
    }
    static StudioDataInput.Context empty(){return new StudioDataInput.Context(){public boolean available(VariableDomain domain){return true;}public OptionalDouble variable(VariableDomain domain,com.reality.core.id.VariableId id){return OptionalDouble.of(5);}public OptionalDouble builtin(VariableDomain domain,String key){return OptionalDouble.empty();}};}
}

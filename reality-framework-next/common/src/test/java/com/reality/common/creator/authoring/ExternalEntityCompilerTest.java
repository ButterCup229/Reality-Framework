package com.reality.common.creator.authoring;

import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.EntityResolutionCache;
import com.reality.core.creator.graph.StudioDataInput;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalEntityCompilerTest {
    @TempDir Path directory;
    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"entityqa:san","domain":"player","initial":50},{"id":"entityqa:charge","domain":"entity","initial":1}],"canvas":{"boards":[{"id":"entity-content","name":"两种生物视图","values":{"entityqa:charge":1},"nodes":[
        {"id":"root","type":"object","kind":"entity","props":{"appearance":"minecraft:pig"}},
        {"id":"health","type":"function","ability":"health","parentId":"root","params":{"health":100}},
        {"id":"check","type":"check","mode":"all","priority":4,"conditions":[{"source":"actor","ref":"entityqa:san","op":"<","value":20},{"source":"self","ref":"entityqa:charge","op":">=","value":1}]},
        {"id":"changed","type":"object","kind":"entity","props":{"appearance":"minecraft:villager","entityProfession":"librarian","entityProfessionLevel":"diamond","entityBiome":"desert","visualScale":1.5,"entityGear_head":"gold"}},
        {"id":"health2","type":"function","ability":"health","parentId":"changed","params":{"health":200}},
        {"id":"loot","type":"function","ability":"loot","parentId":"changed","params":{"drop":"minecraft:diamond"}}],"edges":[
        {"from":"root","to":"health","port":"next","mount":true},{"from":"root","to":"check","port":"next"},{"from":"check","to":"changed","port":"yes"},{"from":"changed","to":"health2","port":"next","mount":true},{"from":"changed","to":"loot","port":"next","mount":true}]}]}}}}
        """).getAsJsonObject();}
    public static StudioDataInput.Context context(double san,boolean bound){return new StudioDataInput.Context(){
        public boolean available(VariableDomain d){return d!=VariableDomain.ITEM;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return d==VariableDomain.PLAYER?OptionalDouble.of(san):d==VariableDomain.ENTITY&&bound?OptionalDouble.of(1):OptionalDouble.empty();}
        public OptionalDouble builtin(VariableDomain d,String k){return OptionalDouble.empty();}
    };}
    @Test void entityDomainIdentityAndPerViewerFormsRemainSeparate(){
        var doc=document();var original=doc.deepCopy();var result=ExternalContentCompiler.compile(doc,"entity-content");var entity=result.entity();
        assertNull(result.item());assertNotNull(entity);assertEquals(original,doc);assertEquals("minecraft:pig",entity.baseType());
        var a=entity.canvas().resolve("","",context(50,true));var b=entity.canvas().resolve("","",context(10,true));
        assertEquals("minecraft:pig",a.appearance());assertEquals("minecraft:villager",b.appearance());assertEquals(100,entity.properties(a).health());assertEquals(200,entity.properties(b).health());
        assertEquals("minecraft:golden_helmet",entity.properties(b).visual().equipment().get("head"));assertEquals(5,entity.properties(b).visual().professionLevel());assertEquals("minecraft:air",entity.properties(b).visual().equipment().get("chest"));
        assertEquals("minecraft:pig",entity.canvas().resolve("","",context(10,false)).appearance());
        assertTrue(result.definitions().stream().anyMatch(d->d.id().toString().equals("entityqa:charge")&&d.domain()==VariableDomain.ENTITY));
        assertTrue(entity.canvas().references().stream().noneMatch(r->r.source()==VariableDomain.ITEM));
    }
    @Test void wrongPartitionAndDisconnectedMountNeverSilentlyPublish(){
        var doc=document();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").get(1).getAsJsonObject().addProperty("domain","item");
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"entity-content"));
        var disconnected=document();ExternalContentCompilerTest.board(disconnected).getAsJsonArray("edges").remove(0);assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(disconnected,"entity-content"));
    }
    @Test void selectionCacheSeparatesMissingBindingsViewersAndHotEdits(){
        var entity=ExternalContentCompiler.compile(document(),"entity-content").entity();var cache=new EntityResolutionCache(2,2);
        for(int i=0;i<10_000;i++)assertEquals("minecraft:villager",cache.resolve(entity,context(10,true)).appearance());
        assertEquals(1,cache.evaluations());assertEquals(9999,cache.hits());
        assertEquals("minecraft:pig",cache.resolve(entity,context(10,false)).appearance());
        assertEquals("minecraft:pig",cache.resolve(entity,context(50,true)).appearance());assertEquals(2,cache.size());
        var doc=document();board(doc).getAsJsonArray("nodes").get(3).getAsJsonObject().getAsJsonObject("props").addProperty("appearance","minecraft:cow");var edited=ExternalContentCompiler.compile(doc,"entity-content").entity();
        assertEquals("minecraft:cow",cache.resolve(edited,context(10,true)).appearance());cache.clear();assertEquals(0,cache.size());
    }
    @Test void libraryRoundTripAndOptimisticUpdatePreserveBadSource()throws Exception{
        var entity=ExternalContentCompiler.compile(document(),"entity-content").entity();var store=new EntityBlueprintStore(directory);store.save(entity,null);
        var disk=Files.readString(directory.resolve("creator-entities.json"));assertEquals(entity,new EntityBlueprintStore(directory).find(entity.id()).orElseThrow());
        assertThrows(IllegalStateException.class,()->store.save(entity,null));assertEquals(disk,Files.readString(directory.resolve("creator-entities.json")));
        Files.writeString(directory.resolve("creator-entities.json"),"{broken");assertThrows(java.io.IOException.class,()->new EntityBlueprintStore(directory));assertEquals("{broken",Files.readString(directory.resolve("creator-entities.json")));
    }
    @Test void eventOutputsAndUnimplementedFeaturesAreNotDiscarded(){
        var doc=document();var b=board(doc);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"out\",\"type\":\"effect\",\"effect\":\"add\"}"));b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"health\",\"to\":\"out\",\"port\":\"next\"}"));
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"entity-content"));
        var custom=document();board(custom).getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").addProperty("modelAsset","model");assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(custom,"entity-content"));
    }
    public static JsonObject eventDocument(String event,String players,String target,String effect){
        var doc=document();var b=board(doc);b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"event\",\"type\":\"trigger\",\"event\":\""+event+"\",\"players\":"+players+"}"));
        b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"effect\",\"type\":\"effect\",\"effect\":\""+effect+"\",\"target\":\""+target+"\",\"ref\":\""+(target.equals("self")?"entityqa:charge":"entityqa:san")+"\",\"text\":\"minecraft:strength\",\"duration\":100,\"value\":1}"));
        b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\"event\",\"port\":\"next\"}"));b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"event\",\"to\":\"effect\",\"port\":\"next\"}"));return doc;
    }
    @Test void eventGraphsUseEntityPartitionAndKeepPureAppearanceSeparate(){
        var doc=eventDocument("interact","{\"mode\":\"user\"}","self","add");var original=doc.deepCopy();var result=ExternalContentCompiler.compile(doc,"entity-content").entity();
        assertEquals(original,doc);assertEquals(1,result.events().size());var event=result.events().getFirst();
        assertEquals(com.reality.core.event.EventType.ON_INTERACT,event.program().event());assertEquals(result.canvas().nodes().getFirst().id(),event.program().owner());assertEquals("user",event.players().mode());
        assertEquals(VariableDomain.ENTITY,event.program().evaluate(context(50,true)).getFirst().target());
        assertEquals(3,result.canvas().nodes().size(),"event-only cards never enter visual selection");
        var nativeSelf=ExternalContentCompiler.compile(eventDocument("hurt","{\"mode\":\"none\"}","self","status"),"entity-content").entity().events().getFirst().program();
        assertEquals(VariableDomain.ENTITY,nativeSelf.evaluate(context(50,true)).getFirst().target());assertNotNull(nativeSelf.evaluate(context(50,true)).getFirst().nativeStatus());
    }
    @Test void firstEventUpgradeBacksUpExactVersionOneSource()throws Exception{
        var entity=ExternalContentCompiler.compile(document(),"entity-content").entity();var legacy=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new EntityBlueprintStore.Catalog(1,List.of(entity))).getAsJsonObject();legacy.getAsJsonArray("entities").get(0).getAsJsonObject().remove("events");String source=legacy.toString();Files.writeString(directory.resolve("creator-entities.json"),source);
        var store=new EntityBlueprintStore(directory);assertTrue(store.find(entity.id()).orElseThrow().events().isEmpty());assertEquals(source,Files.readString(directory.resolve("creator-entities.json")),"read does not migrate");
        var updated=ExternalContentCompiler.compile(eventDocument("interact","{\"mode\":\"user\"}","self","add"),"entity-content").entity();store.save(updated,entity);
        try(var backups=Files.list(directory)){var file=backups.filter(p->p.getFileName().toString().endsWith(".backup")).findFirst().orElseThrow();assertEquals(source,Files.readString(file));}
        assertEquals(EntityBlueprintStore.FORMAT,new EntityBlueprintStore(directory).catalog().format());assertEquals(updated,new EntityBlueprintStore(directory).find(entity.id()).orElseThrow());
    }
    @Test void entityEventsRejectInventedActorsAndAcceptPersistentWaits(){
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(eventDocument("tick","{\"mode\":\"user\"}","actor","add"),"entity-content"));
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(eventDocument("attack","{\"mode\":\"target\"}","actor","add"),"entity-content"));
        var attack=ExternalContentCompiler.compile(eventDocument("attack","{\"mode\":\"target\"}","target","add"),"entity-content").entity();assertEquals("target",attack.events().getFirst().players().mode());
        var waiting=eventDocument("interact","{\"mode\":\"user\"}","self","add");var trigger=board(waiting).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->"event".equals(n.get("id").getAsString())).findFirst().orElseThrow();
        trigger.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":20,\"exit\":\"continue\"}}"));
        assertNotNull(ExternalContentCompiler.compile(waiting,"entity-content").entity().events().getFirst().program().delay());
    }
    @Test void sustainedEntityStatesOnlyRenewAndNeverInventAnActor(){
        var doc=eventDocument("sustain","{\"mode\":\"none\"}","self","status");
        var program=ExternalContentCompiler.compile(doc,"entity-content").entity().events().getFirst().program();
        assertEquals(com.reality.core.event.EventType.CONDITION_SUSTAINED,program.event());assertNull(program.schedule());
        assertEquals(VariableDomain.ENTITY,program.evaluate(context(50,true)).getFirst().target());
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(eventDocument("sustain","{\"mode\":\"user\"}","actor","status"),"entity-content"));
        assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(eventDocument("sustain","{\"mode\":\"none\"}","self","add"),"entity-content"));
        var trigger=board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->"event".equals(n.get("id").getAsString())).findFirst().orElseThrow();
        trigger.add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":20,\"exit\":\"continue\"}}"));assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"entity-content"));
    }
    @Test void spatialEntityAcceptsSelfOrSelectedPlayerButNeverHistoricActor(){
        var doc=eventDocument("enter_range","{\"mode\":\"none\"}","self","add");var trigger=board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->"event".equals(n.get("id").getAsString())).findFirst().orElseThrow();
        trigger.add("mounts",JsonParser.parseString("{\"range\":{\"enabled\":true,\"mode\":\"enter\",\"region\":{\"subject\":\"self\",\"shape\":\"sphere\",\"origin\":\"fixed\",\"dimension\":\"minecraft:overworld\",\"radius\":5}}}"));
        var compiled=ExternalContentCompiler.compile(doc,"entity-content").entity();assertNotNull(compiled.events().getFirst().program().transition());assertEquals(compiled,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(compiled),EntityBlueprint.class));
        trigger.getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region").addProperty("subject","actor");assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"entity-content"));
    }
    @Test void changeReferencesAreRestoredToEntityAndNeverBorrowAnActor(){
        var doc=eventDocument("change","{\"mode\":\"none\"}","self","add");var trigger=board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->"event".equals(n.get("id").getAsString())).findFirst().orElseThrow();
        trigger.addProperty("watchMode","selected");trigger.add("watches",JsonParser.parseString("[{\"source\":\"self\",\"ref\":\"entityqa:charge\"}]"));
        var program=ExternalContentCompiler.compile(doc,"entity-content").entity().events().getFirst().program();assertEquals(VariableDomain.ENTITY,program.changeWatch().references().getFirst().source());assertTrue(program.changeWatch().matches(com.reality.core.holder.HolderType.ENTITY,VariableId.parse("entityqa:charge")));assertFalse(program.changeWatch().matches(com.reality.core.holder.HolderType.ITEM,VariableId.parse("entityqa:charge")));
        trigger.add("watches",JsonParser.parseString("[{\"source\":\"actor\",\"ref\":\"entityqa:san\"}]"));assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"entity-content"));
    }
    @Test void cumulativeEntityEventsHaveAnActualParticipant(){
        var doc=eventDocument("interact","{\"mode\":\"user\"}","target","add");
        var trigger=board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->"event".equals(n.get("id").getAsString())).findFirst().orElseThrow();
        trigger.add("events",JsonParser.parseString("[\"interact\",\"hurt\"]"));trigger.addProperty("eventMode","all");
        assertEquals("all",ExternalContentCompiler.compile(doc,"entity-content").entity().events().getFirst().program().combination().mode());
        trigger.add("players",JsonParser.parseString("{\"mode\":\"none\"}"));assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"entity-content"),"no-player audience cannot have target outputs");
        board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->"effect".equals(n.get("id").getAsString())).findFirst().orElseThrow().addProperty("target","actor");
        assertEquals("none",ExternalContentCompiler.compile(doc,"entity-content").entity().events().getFirst().players().mode());
        board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->"effect".equals(n.get("id").getAsString())).findFirst().orElseThrow().addProperty("target","target");
        trigger.add("players",JsonParser.parseString("{\"mode\":\"target\"}"));trigger.add("events",JsonParser.parseString("[\"attack\",\"attack\"]"));trigger.addProperty("event","attack");trigger.addProperty("eventMode","ordered");
        assertEquals("ordered",ExternalContentCompiler.compile(doc,"entity-content").entity().events().getFirst().program().combination().mode());
    }
    @Test void mountedEntityActionsAndTimersHaveStableDistinctIdentity(){
        var doc=eventDocument("interact","{\"mode\":\"user\"}","self","add");var b=board(doc);var event=b.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->"event".equals(n.get("id").getAsString())).findFirst().orElseThrow();
        event.remove("event");event.addProperty("type","function");event.addProperty("parentId","root");event.addProperty("ability","attack");event.add("players",JsonParser.parseString("{\"mode\":\"target\"}"));event.add("params",JsonParser.parseString("{\"damage\":7}"));
        b.getAsJsonArray("edges").asList().stream().map(JsonElement::getAsJsonObject).filter(e->"event".equals(e.get("to").getAsString())).forEach(e->e.addProperty("mount",true));
        var attack=ExternalContentCompiler.compile(doc,"entity-content").entity();assertEquals(7,attack.properties().get(attack.events().getFirst().program().owner()).damage());assertEquals(1,attack.events().size());
        event.addProperty("ability","tick");event.add("players",JsonParser.parseString("{\"mode\":\"none\"}"));event.add("params",JsonParser.parseString("{\"timerMode\":\"daily\",\"dayTime\":1200}"));
        var timer=ExternalContentCompiler.compile(doc,"entity-content").entity().events().getFirst();assertEquals("daily",timer.program().schedule().timerMode());assertEquals(1200,timer.program().schedule().dayTime());
    }
    @Test void equalLooksWithDifferentEventBehaviorRemainAConflict(){
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"entityqa:charge","domain":"entity","initial":1}],"canvas":{"boards":[{"id":"entity-content","name":"实体分支冲突","values":{"entityqa:charge":1},"nodes":[{"id":"root","type":"object","kind":"entity","props":{"appearance":"minecraft:pig"}},{"id":"check","type":"check","mode":"all","priority":5,"conditions":[]}],"edges":[{"from":"root","to":"check","port":"next"}]}]}}}}
          """).getAsJsonObject();var b=board(doc);
        for(String id:List.of("a","b")){
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\""+id+"\",\"type\":\"object\",\"kind\":\"entity\",\"props\":{\"appearance\":\"minecraft:villager\"}}"));
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\""+id+"-t\",\"type\":\"trigger\",\"event\":\"interact\"}"));
            b.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\""+id+"-e\",\"type\":\"effect\",\"effect\":\"add\",\"target\":\"self\",\"ref\":\"entityqa:charge\",\"value\":"+(id.equals("a")?1:2)+"}"));
            b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"check\",\"to\":\""+id+"\",\"port\":\"yes\"}"));
            b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+id+"\",\"to\":\""+id+"-t\",\"port\":\"next\"}"));
            b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+id+"-t\",\"to\":\""+id+"-e\",\"port\":\"next\"}"));
        }
        assertNull(ExternalContentCompiler.compile(doc,"entity-content").entity().canvas().resolve("","",context(50,true)).stateId());
        b.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->"b-e".equals(n.get("id").getAsString())).findFirst().orElseThrow().addProperty("value",1);
        assertNotNull(ExternalContentCompiler.compile(doc,"entity-content").entity().canvas().resolve("","",context(50,true)).stateId(),"identical copied behavior remains equivalent");
        b.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->"b-t".equals(n.get("id").getAsString())).findFirst().orElseThrow().add("mounts",JsonParser.parseString("{\"timer\":{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":20,\"exit\":\"continue\"}}"));
        assertNull(ExternalContentCompiler.compile(doc,"entity-content").entity().canvas().resolve("","",context(50,true)).stateId(),"same appearance and output but delayed behavior is not equivalent to immediate");
    }
    public static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
}

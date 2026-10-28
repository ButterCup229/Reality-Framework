package com.reality.common.creator.authoring;

import com.reality.common.creator.content.BlockAuthoringSourceStore;
import com.reality.common.creator.content.BlockInstanceOverrideStore;
import com.reality.common.creator.content.EntityAuthoringSourceStore;
import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.EntityInstanceOverrideStore;
import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasTimeWindow;

import com.google.gson.*;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalObjectPeriodicAnyTest {
    @TempDir Path directory;
    public static JsonObject document(boolean block,String...events){
        var doc=block?ExternalObjectPeriodicWindowTest.blockDocument():ExternalObjectPeriodicWindowTest.entityDocument();
        var t=trigger(doc,block);t.addProperty("event",events[0]);var list=new JsonArray();for(String e:events)list.add(e);t.add("events",list);t.addProperty("eventMode","any");t.addProperty("ticks",20);t.remove("players");return doc;
    }
    public static JsonObject trigger(JsonObject doc,boolean block){return ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),block?"change":"event");}
    public static ItemBlueprint placed(JsonObject doc){return ExternalContentCompiler.compile(doc,"place-test").item();}
    public static EntityBlueprint entity(JsonObject doc){return ExternalContentCompiler.compile(doc,"entity-content").entity();}
    public static CanvasEventProgram program(JsonObject doc,boolean block){return block?placed(doc).placements().values().iterator().next().events().getFirst().program():entity(doc).events().getFirst().program();}
    private static <T> void envelope(T value,Class<T> type,int old){
        assertEquals(value,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(value),type));
        var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(value).getAsJsonObject();json.addProperty("format",old);assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,type));
    }
    @Test void firstEventOrderDoesNotChangeAutomaticAudienceOrPeriodicSchedule(){
        for(boolean block:List.of(true,false))for(var events:List.of(new String[]{"interact","tick"},new String[]{"tick","interact"})){
            var doc=document(block,events);var original=doc.deepCopy();var p=program(doc,block);
            assertTrue(p.periodicCombination());assertFalse(p.combination().persistent());assertEquals(20,p.schedule().interval());assertTrue(p.accepts(EventType.ON_INTERACT));assertTrue(p.accepts(EventType.INTERVAL));assertFalse(p.accepts(EventType.ON_EAT_COMPLETE));
            assertTrue(p.timerInputDue(20,1000,0,null,null));assertFalse(p.timerInputDue(19,1000,0,null,null));assertFalse(p.timerInputDue(20,12000,0,null,null));
            assertEquals("none",block?placed(doc).placements().values().iterator().next().events().getFirst().players().mode():entity(doc).events().getFirst().players().mode());
            assertEquals(original,doc);assertEquals(p,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),CanvasEventProgram.class));
        }
    }
    @Test void rangeAndDelayKeepSeparateClockAndInputWindow(){
        for(boolean block:List.of(true,false)){
            var doc=document(block,"interact","tick");var t=trigger(doc,block);
            t.add("players",JsonParser.parseString("{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":8}}"));
            t.getAsJsonObject("mounts").add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}"));
            t.getAsJsonObject("mounts").add("range",JsonParser.parseString("{\"enabled\":true,\"mode\":\"inside\",\"region\":{\"subject\":\"target\",\"shape\":\"dimension\",\"origin\":\"fixed\",\"dimension\":\"minecraft:overworld\"}}"));
            var p=program(doc,block);assertEquals(20,p.schedule().interval());assertEquals(3,p.delay().timer().duration());assertEquals("target",p.delay().range().region().subject());assertEquals(new CanvasTimeWindow(22000,2000),p.timeWindow());
        }
    }
    @Test void anyPeriodCannotBorrowAnActorAndDoesNotAllowForeignEvents(){
        for(boolean block:List.of(true,false)){
            for(String mode:List.of("user","target")){var doc=document(block,"interact","tick");trigger(doc,block).add("players",JsonParser.parseString("{\"mode\":\""+mode+"\"}"));assertThrows(RuntimeException.class,()->program(doc,block));}
            for(String event:List.of("eat","sustain","enter_range","leave_range")){var doc=document(block,"tick",event);assertThrows(RuntimeException.class,()->program(doc,block),event);}
            var changed=program(document(block,"tick","change"),block);assertNotNull(changed.changeWatch());assertNotNull(changed.schedule());
            for(String role:List.of("actor","observer","target")){
                var doc=document(block,"tick","interact");var out=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"effect");out.addProperty("target",role);
                if(block){doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"place:player\",\"domain\":\"player\",\"initial\":0}"));out.addProperty("ref","place:player");}else out.addProperty("ref","entityqa:san");
                assertThrows(IllegalArgumentException.class,()->program(doc,block),role);
                if(role.equals("target")){trigger(doc,block).add("players",JsonParser.parseString("{\"mode\":\"range\",\"region\":{\"subject\":\"target\",\"shape\":\"sphere\",\"origin\":\"self\",\"dimension\":\"*\",\"radius\":8}}"));assertDoesNotThrow(()->program(doc,block));}
            }
        }
    }
    @Test void entityDeathIsAllowedWithoutGrantingItemsOrBlocksDeathEvents(){
        assertTrue(program(document(false,"die","tick"),false).accepts(EventType.ON_DEATH));assertThrows(IllegalArgumentException.class,()->program(document(true,"die","tick"),true));
        var item=ExternalDirectTriggerTest.document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(item),"trigger");t.addProperty("event","die");t.add("events",JsonParser.parseString("[\"die\",\"tick\"]"));t.addProperty("eventMode","any");assertThrows(IllegalArgumentException.class,()->ExternalDirectTriggerTest.item(item));
    }
    @Test void compiledStoresAndOverridesRequireTheNewSemanticVersions(){
        var item=placed(document(true,"interact","tick"));var entity=entity(document(false,"tick","interact"));
        envelope(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)),ItemBlueprintStore.Catalog.class,36);
        envelope(new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT,List.of(entity)),EntityBlueprintStore.Catalog.class,14);
        envelope(new ItemDefinitionSnapshotStore.Entry(ItemDefinitionSnapshotStore.FORMAT,ItemDefinitionSnapshotStore.fingerprint(item),item.id(),item),ItemDefinitionSnapshotStore.Entry.class,14);
        var block=item.placements().values().iterator().next();var bl=new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",0,item.id(),block.id());
        envelope(new BlockInstanceOverrideStore.Entry(BlockInstanceOverrideStore.FORMAT,bl,1,block),BlockInstanceOverrideStore.Entry.class,9);
        var el=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id());envelope(new EntityInstanceOverrideStore.Entry(EntityInstanceOverrideStore.FORMAT,el,1,entity),EntityInstanceOverrideStore.Entry.class,9);
    }
    @Test void selfContainedAuthorSourcesRetainTheirExactDraftAndRejectOldVersions(){
        var bd=document(true,"interact","tick");var ed=document(false,"tick","interact");var originals=List.of(bd.deepCopy(),ed.deepCopy());var item=placed(bd);var entity=entity(ed);var block=item.placements().values().iterator().next();
        envelope(ItemAuthoringSourceStore.create(item.id(),bd,"place-test",item),ItemAuthoringSourceStore.Source.class,14);
        envelope(BlockAuthoringSourceStore.create(item.id(),bd,"place-test",block,Map.of()),BlockAuthoringSourceStore.Source.class,10);
        envelope(EntityAuthoringSourceStore.create(entity.id(),ed,"entity-content",entity,Map.of()),EntityAuthoringSourceStore.Source.class,9);
        assertEquals(originals,List.of(bd,ed));
    }
    @Test void previousCatalogRemainsReadableAndFirstUpgradeKeepsAnExactBackup()throws Exception{
        var old=placed(ExternalObjectPeriodicWindowTest.blockDocument());var next=placed(document(true,"interact","tick"));var file=directory.resolve("creator-items.json");
        var original="\r\n "+com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ItemBlueprintStore.Catalog(36,List.of(old)))+" \r\n";Files.writeString(file,original);var timestamp=Files.getLastModifiedTime(file);var store=new ItemBlueprintStore(directory);
        assertEquals(36,store.catalog().format());assertEquals(original,Files.readString(file));assertEquals(timestamp,Files.getLastModifiedTime(file));store.save(next,old,ignored->{});
        assertEquals(next,new ItemBlueprintStore(directory).find(next.id()).orElseThrow());try(var files=Files.list(directory)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
}

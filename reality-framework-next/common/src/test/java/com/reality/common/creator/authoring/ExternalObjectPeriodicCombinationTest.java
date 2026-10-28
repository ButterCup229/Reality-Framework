package com.reality.common.creator.authoring;

import com.reality.common.creator.content.BlockAuthoringSourceStore;
import com.reality.common.creator.content.BlockInstanceOverrideStore;
import com.reality.common.creator.content.EntityAuthoringSourceStore;
import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.EntityInstanceOverrideStore;
import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalObjectPeriodicCombinationTest {
    public static JsonObject document(boolean block,String mode,String players,String...events){
        var doc=ExternalObjectPeriodicAnyTest.document(block,events);var trigger=ExternalObjectPeriodicAnyTest.trigger(doc,block);
        trigger.addProperty("eventMode",mode);trigger.add("players",JsonParser.parseString("{\"mode\":\""+players+"\"}"));return doc;
    }
    @Test void physicalClocksAllowAllAndOrderedWithoutChangingSourceOrAudience(){
        for(boolean block:List.of(true,false))for(String mode:List.of("all","ordered"))for(var order:List.of(new String[]{"interact","tick"},new String[]{"tick","interact"})){
            var doc=document(block,mode,"user",order);var original=doc.deepCopy();var p=ExternalObjectPeriodicAnyTest.program(doc,block);
            assertTrue(p.periodicCombination());assertTrue(p.combination().requiresParticipant());assertTrue(p.combination().persistent());
            assertEquals(20,p.schedule().interval());assertEquals(mode,p.combination().mode());assertEquals(original,doc);
            assertEquals(p,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),CanvasEventProgram.class));
        }
        var hit=document(false,"all","target","attack","tick");assertDoesNotThrow(()->ExternalObjectPeriodicAnyTest.program(hit,false));
        assertThrows(RuntimeException.class,()->ExternalObjectPeriodicAnyTest.program(document(false,"all","user","attack","tick"),false));
        assertThrows(RuntimeException.class,()->ExternalObjectPeriodicAnyTest.program(document(false,"all","target","interact","tick"),false));
    }
    @Test void sourceOnlyClockSequenceHasNoInventedParticipant(){
        for(boolean block:List.of(true,false)){
            var p=ExternalObjectPeriodicAnyTest.program(document(block,"ordered","none","tick","tick"),block);
            assertFalse(p.combination().requiresParticipant());assertFalse(p.combination().stepClock(20,"a",null).fire());
            assertTrue(p.combination().stepClock(40,"b",p.combination().stepClock(20,"a",null).next()).fire());
        }
    }
    @Test void cumulativeClockStillCannotBorrowActorAndCanKeepIndependentDelay(){
        for(boolean block:List.of(true,false)){
            var doc=document(block,"all","user","interact","tick");var t=ExternalObjectPeriodicAnyTest.trigger(doc,block);
            t.getAsJsonObject("mounts").add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}"));
            assertEquals(3,ExternalObjectPeriodicAnyTest.program(doc,block).delay().timer().duration());
            var out=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"effect");out.addProperty("target","actor");
            if(block){doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"place:player\",\"domain\":\"player\",\"initial\":0}"));out.addProperty("ref","place:player");}else out.addProperty("ref","entityqa:san");
            assertThrows(RuntimeException.class,()->ExternalObjectPeriodicAnyTest.program(doc,block));out.addProperty("target","target");assertDoesNotThrow(()->ExternalObjectPeriodicAnyTest.program(doc,block));
        }
    }
    private static <T> void oldRejected(T current,Class<T> type,int old){
        assertEquals(current,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(current),type));
        var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(current).getAsJsonObject();json.addProperty("format",old);assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,type));
    }
    @Test void allSourceAndCompiledEnvelopesRejectNewSemanticsWithAnOldVersion(){
        var bd=document(true,"all","user","interact","tick");var ed=document(false,"ordered","target","attack","tick");
        var item=ExternalObjectPeriodicAnyTest.placed(bd);var entity=ExternalObjectPeriodicAnyTest.entity(ed);var block=item.placements().values().iterator().next();
        oldRejected(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)),ItemBlueprintStore.Catalog.class,37);
        oldRejected(new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT,List.of(entity)),EntityBlueprintStore.Catalog.class,15);
        oldRejected(new ItemDefinitionSnapshotStore.Entry(ItemDefinitionSnapshotStore.FORMAT,ItemDefinitionSnapshotStore.fingerprint(item),item.id(),item),ItemDefinitionSnapshotStore.Entry.class,15);
        oldRejected(ItemAuthoringSourceStore.create(item.id(),bd,"place-test",item),ItemAuthoringSourceStore.Source.class,15);
        oldRejected(BlockAuthoringSourceStore.create(item.id(),bd,"place-test",block,Map.of()),BlockAuthoringSourceStore.Source.class,11);
        oldRejected(EntityAuthoringSourceStore.create(entity.id(),ed,"entity-content",entity,Map.of()),EntityAuthoringSourceStore.Source.class,10);
        oldRejected(new BlockInstanceOverrideStore.Entry(BlockInstanceOverrideStore.FORMAT,new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",0,item.id(),block.id()),1,block),BlockInstanceOverrideStore.Entry.class,10);
        oldRejected(new EntityInstanceOverrideStore.Entry(EntityInstanceOverrideStore.FORMAT,new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id()),1,entity),EntityInstanceOverrideStore.Entry.class,10);
    }
}

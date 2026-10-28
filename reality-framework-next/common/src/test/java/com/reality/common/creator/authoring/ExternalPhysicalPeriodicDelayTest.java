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

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static com.reality.common.creator.authoring.ExternalObjectPeriodicWindowTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalPhysicalPeriodicDelayTest {
    static void waiting(JsonObject trigger){
        trigger.addProperty("ticks",7);
        trigger.getAsJsonObject("mounts").add("timer",JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"continue\"}"));
    }
    static JsonObject held(){var d=itemDocument();waiting(node(board(d),"trigger"));return d;}
    static JsonObject placedDocument(){var d=blockDocument();waiting(ExternalBlockEventTest.node(d,"change"));return d;}
    static JsonObject mob(){var d=entityDocument();waiting(node(board(d),"event"));return d;}
    private static void clocks(CanvasEventProgram p){
        assertTrue(p.singlePeriodicDelay());assertTrue(p.singlePeriodicWindow());assertNull(p.combination());
        assertEquals(7,p.schedule().interval());assertEquals(3,p.delay().timer().duration());
        assertFalse(p.timerInputDue(3,1000,0,null,null));assertTrue(p.timerInputDue(7,1000,0,null,null));
        assertFalse(p.timerInputDue(7,12000,0,null,null));assertFalse(p.timerInputDue(7,1000,1,7L,null));
    }
    @Test void itemBlockAndEntityUseIndependentInputAndWaitClocks(){
        var held=held();var placed=placedDocument();var mob=mob();var original=List.of(held.deepCopy(),placed.deepCopy(),mob.deepCopy());
        var item=item(held);var block=placed(placed);var entity=entity(mob);
        clocks(item.events().getFirst());clocks(block.placements().values().iterator().next().events().getFirst().program());clocks(entity.events().getFirst().program());
        assertEquals(original,List.of(held,placed,mob));
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        assertEquals(entity,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(entity),EntityBlueprint.class));
    }
    @Test void delayDoesNotRequireWindowAndCannotHideAnInvalidInputInterval(){
        var doc=held();var t=node(board(doc),"trigger");t.getAsJsonObject("mounts").remove("window");
        var p=item(doc).events().getFirst();assertTrue(p.singlePeriodicDelay());assertNull(p.timeWindow());assertEquals(7,p.schedule().interval());
        t.addProperty("ticks",0);assertThrows(IllegalArgumentException.class,()->item(doc));
        t.addProperty("ticks",7.5);assertThrows(IllegalArgumentException.class,()->item(doc));
    }
    @Test void disablingDelayKeepsInputIdentityAndCadence(){
        var doc=held();var before=item(doc).events().getFirst();node(board(doc),"trigger").getAsJsonObject("mounts").getAsJsonObject("timer").addProperty("enabled",false);
        var after=item(doc).events().getFirst();assertEquals(before.id(),after.id());assertEquals(before.schedule(),after.schedule());assertNull(after.delay());
    }
    @Test void groundKeepsIndependentClocksAndInventedPhysicalUsersRemainRejected(){
        var ground=groundDocument();waiting(node(ExternalGroundCompilerTest.ground(ground),"trigger"));clocks(item(ground).events().getLast());
        var block=placedDocument();ExternalBlockEventTest.node(block,"change").add("players",JsonParser.parseString("{\"mode\":\"user\"}"));assertThrows(IllegalArgumentException.class,()->placed(block));
        var mob=mob();node(board(mob),"event").add("players",JsonParser.parseString("{\"mode\":\"target\"}"));assertThrows(IllegalArgumentException.class,()->entity(mob));
    }
    private static <T> void rejects(T value,Class<T> type,int old){
        assertEquals(value,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(value),type));
        var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(value).getAsJsonObject();json.addProperty("format",old);
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,type));
    }
    @Test void allCompiledEnvelopesRequireTheNewFormat(){
        var item=item(held());var placed=placed(placedDocument());var entity=entity(mob());var block=placed.placements().values().iterator().next();
        for(var value:List.of(item,placed))rejects(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(value)),ItemBlueprintStore.Catalog.class,28);
        rejects(new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT,List.of(entity)),EntityBlueprintStore.Catalog.class,10);
        rejects(new ItemDefinitionSnapshotStore.Entry(ItemDefinitionSnapshotStore.FORMAT,ItemDefinitionSnapshotStore.fingerprint(item),item.id(),item),ItemDefinitionSnapshotStore.Entry.class,6);
        rejects(new BlockInstanceOverrideStore.Entry(BlockInstanceOverrideStore.FORMAT,new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",1,placed.id(),block.id()),1,block),BlockInstanceOverrideStore.Entry.class,5);
        rejects(new EntityInstanceOverrideStore.Entry(EntityInstanceOverrideStore.FORMAT,new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id()),1,entity),EntityInstanceOverrideStore.Entry.class,5);
    }
    @Test void exactAuthorSourcesRequireTheNewFormat(){
        var itemDoc=held();var item=item(itemDoc);rejects(ItemAuthoringSourceStore.create(item.id(),itemDoc,"direct",item),ItemAuthoringSourceStore.Source.class,6);
        var blockDoc=placedDocument();var placed=placed(blockDoc);var block=placed.placements().values().iterator().next();
        rejects(BlockAuthoringSourceStore.create(placed.id(),blockDoc,"place-test",block,Map.of()),BlockAuthoringSourceStore.Source.class,6);
        var entityDoc=mob();var entity=entity(entityDoc);rejects(EntityAuthoringSourceStore.create(entity.id(),entityDoc,"entity-content",entity),EntityAuthoringSourceStore.Source.class,5);
    }
}

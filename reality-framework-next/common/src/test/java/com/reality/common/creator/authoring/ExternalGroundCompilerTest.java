package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemResolutionCache;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;

public class ExternalGroundCompilerTest {
    @TempDir Path dir;
    public static JsonObject document(){
        var doc=ExternalDirectTriggerTest.document();var b=board(doc);b.addProperty("ownerId","one-item");
        node(b,"root").getAsJsonObject("props").addProperty("handSkin","minecraft:bread");
        var ground=b.deepCopy();ground.addProperty("id","dropped");ground.addProperty("form","ground");
        node(ground,"root").getAsJsonObject("props").addProperty("appearance","minecraft:diamond");
        node(ground,"trigger").addProperty("event","tick");node(ground,"trigger").addProperty("ticks",20);
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").add(ground);return doc;
    }
    public static JsonObject ground(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(1).getAsJsonObject();}
    @Test void bothFormsShareIdentityAndValuesButNeverShareSelectionCache(){
        var doc=document();var before=doc.deepCopy();var item=item(doc);var context=new ExternalCanvasCompilerTest.Context();var cache=new ItemResolutionCache(2,4);
        var held=cache.resolve(item,context);var dropped=cache.resolve(item,context,ItemBlueprint.Form.GROUND);
        assertEquals("minecraft:apple",held.appearance());assertEquals("minecraft:bread",held.handAppearance());assertEquals("minecraft:diamond",dropped.appearance());assertNotEquals(held.stateId(),dropped.stateId());
        var heldRefs=cache.references(item,ItemBlueprint.Form.HELD);var groundRefs=cache.references(item,ItemBlueprint.Form.GROUND);
        for(int i=0;i<10000;i++){assertSame(held,cache.resolve(item,context));assertSame(dropped,cache.resolve(item,context,ItemBlueprint.Form.GROUND));assertSame(heldRefs,cache.references(item,ItemBlueprint.Form.HELD));assertSame(groundRefs,cache.references(item,ItemBlueprint.Form.GROUND));}
        assertEquals(2,cache.evaluations());assertEquals(20000,cache.hits());assertEquals(8,context.values.get("reality:item.energy"));assertEquals(before,doc);
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
    }
    @Test void cachedReferencePlanIsRebuiltOnDefinitionReplacement(){
        var doc=document();var ground=ground(doc);ground.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"visual\",\"type\":\"object\",\"kind\":\"item\",\"props\":{\"appearance\":\"minecraft:stone\"}}"));edge(ground,"pre","visual","yes");
        var original=item(doc);var cache=new ItemResolutionCache(1,2);var oldRefs=cache.references(original,ItemBlueprint.Form.GROUND);assertFalse(oldRefs.isEmpty());
        var groundCheck=node(ground(doc),"pre").getAsJsonArray("conditions").get(0).getAsJsonObject();groundCheck.addProperty("source","world");groundCheck.addProperty("ref","world.test");
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables").add(JsonParser.parseString("{\"id\":\"world.test\",\"domain\":\"world\",\"initial\":0}"));
        var replacement=item(doc);assertEquals(original.id(),replacement.id());assertNotEquals(oldRefs,cache.references(replacement,ItemBlueprint.Form.GROUND));
        assertEquals(replacement.references(ItemBlueprint.Form.GROUND),cache.references(replacement,ItemBlueprint.Form.GROUND));
        assertEquals(original.references(ItemBlueprint.Form.GROUND),cache.references(original,ItemBlueprint.Form.GROUND));
        cache.clear();assertEquals(0,cache.size());
    }
    @Test void noOriginalThrowerOrObserverCanSupplyGroundAutomaticPlayerContext(){
        var doc=document();var item=item(doc);var groundEvent=item.events().stream().filter(e->e.schedule()!=null).findFirst().orElseThrow();
        assertTrue(item.automaticAllowed(groundEvent,ItemBlueprint.Form.GROUND));assertFalse(item.automaticAllowed(groundEvent,ItemBlueprint.Form.HELD));
        assertFalse(item.automaticAllowed(item.events().getFirst(),ItemBlueprint.Form.GROUND));
        var definitions=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("variables");definitions.add(JsonParser.parseString("{\"id\":\"player.sanity\",\"domain\":\"player\",\"initial\":50}"));
        var output=node(ground(doc),"effect");output.addProperty("target","actor");output.addProperty("ref","player.sanity");
        var blocked=item(doc);assertFalse(blocked.automaticAllowed(blocked.events().getLast(),ItemBlueprint.Form.GROUND));
        output.addProperty("target","self");output.addProperty("ref","item.energy");var condition=node(ground(doc),"pre").getAsJsonArray("conditions").get(0).getAsJsonObject();condition.addProperty("source","observer");condition.addProperty("ref","player.sanity");
        var guarded=item(doc);assertFalse(guarded.automaticAllowed(guarded.events().getLast(),ItemBlueprint.Form.GROUND));
    }
    @Test void inheritedAppearanceDoesNotInheritHeldTimersAndOldTabSeedsCannotResetItem(){
        var doc=document();ground(doc).addProperty("inheritBoardId","direct");var item=item(doc);assertNull(item.ground());
        assertTrue(item.events().stream().noneMatch(e->item.automaticAllowed(e,ItemBlueprint.Form.GROUND)));
        ground(doc).remove("inheritBoardId");ground(doc).getAsJsonObject("values").addProperty("item.energy",99);
        assertEquals(8,item(doc).initialValues().get("reality:item.energy"));assertEquals(99,ground(doc).getAsJsonObject("values").get("item.energy").getAsInt());
    }
    @Test void groundRangeUsesItsOwnPositionButCannotBorrowAPlayerCenteredSphere(){
        var doc=document();var mounts=rangeMount();var region=mounts.getAsJsonObject("range").getAsJsonObject("region");region.addProperty("subject","self");region.addProperty("shape","sphere");region.addProperty("radius",8);
        node(ground(doc),"trigger").add("mounts",mounts);
        for(String origin:List.of("fixed","self","actor","observer","target")){
            region.addProperty("origin",origin);var d=item(doc);assertEquals(Set.of("fixed","self").contains(origin),d.automaticAllowed(d.events().getLast(),ItemBlueprint.Form.GROUND),origin);
        }
    }
    @Test void malformedOrUnsupportedGroundBranchesNeverPublishPartialHeldItem(){
        var doc=document();node(ground(doc),"trigger").addProperty("event","eat");assertThrows(IllegalArgumentException.class,()->item(doc));
        node(ground(doc),"trigger").addProperty("event","tick");ground(doc).addProperty("enabled",false);assertThrows(IllegalArgumentException.class,()->item(doc));
        ground(doc).addProperty("enabled",true);assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"dropped"));
    }
    @Test void v8ReadDoesNotWriteAndFirstGroundSaveKeepsExactBackup() throws Exception {
        var old=item(ExternalDirectTriggerTest.document());var tree=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(old).getAsJsonObject();tree.remove("ground");
        for(var raw:tree.getAsJsonObject("canvas").getAsJsonArray("nodes"))raw.getAsJsonObject().remove("handAppearance");
        String original="{\"format\":8,\"items\":["+tree+"]}";var path=dir.resolve("creator-items.json");Files.writeString(path,original);
        var store=new ItemBlueprintStore(dir);assertEquals(old,store.find(old.id()).orElseThrow());assertEquals(original,Files.readString(path));
        var updated=item(document());store.save(updated,old,i->{});assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());
        try(var files=Files.list(dir)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
        assertEquals(updated,new ItemBlueprintStore(dir).find(updated.id()).orElseThrow());
    }
    @Test void independentHandLooksParticipateInParallelConflictChecks(){
        var doc=ExternalCanvasCompilerTest.document();var b=board(doc);b.addProperty("id","direct");b.getAsJsonArray("nodes").remove(4);b.getAsJsonArray("edges").remove(3);
        node(b,"bread").getAsJsonObject("props").addProperty("appearance","minecraft:apple");node(b,"bread").getAsJsonObject("props").addProperty("handSkin","minecraft:diamond");b.getAsJsonArray("edges").get(2).getAsJsonObject().addProperty("port","yes");
        assertEquals("条件冲突",item(doc).resolve(new ExternalCanvasCompilerTest.Context()).stateName());
    }
}

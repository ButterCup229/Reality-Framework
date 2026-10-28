package com.reality.common.creator.trigger;

import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalObjectPeriodicAnyTest;
import com.reality.common.creator.authoring.ExternalObjectPeriodicCombinationTest;
import com.reality.common.creator.authoring.ExternalRangeCombinationTest;
import com.reality.common.creator.editor.CreatorWorkspaceStore;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CanvasCompositeRegionCodecTest {
    static CanvasRegion region(){return new CanvasRegion("target","boxes","fixed","minecraft:overworld",8,8,8,0,0,0,0,0,0,0,List.of(new CanvasRegion.Box(8,0,0,16,8,8)),"any");}
    @Test void roundTripKeepsEveryRegionAndOldJsonShape(){var gson=com.reality.common.creator.schema.CreatorJson.JSON;var r=region();assertEquals(r,gson.fromJson(gson.toJson(r),CanvasRegion.class));var old=new CanvasRegion("actor","box","fixed","*",0,0,0,1,1,1,0,0,0,0);assertEquals(new GsonBuilder().setPrettyPrinting().create().toJson(old),gson.toJson(old));assertFalse(gson.toJson(old).contains("boxes"));}
    @Test void blankCoordinatesCannotBecomeZeroAndInactiveFieldsMayBeBlank(){var gson=com.reality.common.creator.schema.CreatorJson.JSON;var tree=gson.toJsonTree(region()).getAsJsonObject();for(String key:List.of("minX","minY","minZ","maxX","maxY","maxZ")){var draft=tree.deepCopy();draft.add(key,JsonNull.INSTANCE);assertThrows(IllegalArgumentException.class,()->gson.fromJson(draft,CanvasRegion.class));draft.remove(key);assertDoesNotThrow(()->gson.fromJson(draft,CanvasRegion.class),"legacy omitted coordinates retain zero defaults");draft.addProperty("incomplete",true);assertThrows(IllegalArgumentException.class,()->gson.fromJson(draft,CanvasRegion.class));}
        for(String key:List.of("centerX","centerY","centerZ","radius"))tree.add(key,JsonNull.INSTANCE);assertEquals(region(),gson.fromJson(tree,CanvasRegion.class));tree.getAsJsonArray("boxes").get(0).getAsJsonObject().add("maxZ",JsonNull.INSTANCE);assertThrows(IllegalArgumentException.class,()->gson.fromJson(tree,CanvasRegion.class));}
    @Test void incompleteDraftCanBeStoredButCannotBeCompiled(){var doc=ExternalDirectTriggerTest.document();var t=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");var mounts=ExternalRangeCombinationTest.mounts("actor");var range=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(region()).getAsJsonObject();range.addProperty("subject","actor");range.add("minX",JsonNull.INSTANCE);range.addProperty("incomplete",true);mounts.getAsJsonObject("range").addProperty("mode","inside");mounts.getAsJsonObject("range").add("region",range);t.add("mounts",mounts);var persisted=CreatorWorkspaceStore.JSON.fromJson(CreatorWorkspaceStore.JSON.toJson(doc),JsonObject.class);assertFalse(ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(persisted),"trigger").getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region").has("minX"));assertThrows(IllegalArgumentException.class,()->ExternalDirectTriggerTest.item(persisted));}
    @Test void realObjectCompilerPreservesCompositeRangeAndChangeClockModes(){for(boolean block:List.of(true,false))for(String mode:List.of("any","all","ordered")){var doc=ExternalObjectPeriodicCombinationTest.document(block,mode,"none","change","tick");var t=ExternalObjectPeriodicAnyTest.trigger(doc,block);t.addProperty("watchMode","all");var mounts=new JsonObject();var range=new JsonObject();range.addProperty("enabled",true);range.addProperty("mode","inside");var definition=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(region()).getAsJsonObject();definition.addProperty("subject","self");range.add("region",definition);mounts.add("range",range);t.add("mounts",mounts);var p=ExternalObjectPeriodicAnyTest.program(doc,block);assertEquals("boxes",p.nodes().stream().map(CanvasEventProgram.Node::region).filter(Objects::nonNull).findFirst().orElseThrow().shape());assertEquals(p,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),CanvasEventProgram.class));}}
}

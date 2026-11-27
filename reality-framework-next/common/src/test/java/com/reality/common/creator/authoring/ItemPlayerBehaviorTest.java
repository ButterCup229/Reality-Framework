package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.schema.CreatorJson;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Regression from the actual two-meal board: disabled legacy flag is not a subcard switch. */
class ItemPlayerBehaviorTest {
    static final String BOARD="dd11af85-a872-4dfd-af25-7578f14c4358", DANGER="53c7091c-03c6-49af-839c-3d0e2bd97150", BEHAVIOR="cf870e9c-eb8c-4a75-83e0-482c35170619";
    static JsonObject draft() throws IOException {
        try(var in=ItemPlayerBehaviorTest.class.getResourceAsStream("/creator/item-eat-behavior.json")){
            var board=JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(in),StandardCharsets.UTF_8));
            var d=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[],\"canvas\":{\"boards\":[]}}}}").getAsJsonObject();
            d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").add(board);return d;
        }
    }
    static JsonObject action(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject().getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(BEHAVIOR)).findFirst().orElseThrow();}
    static ItemBlueprint compile(JsonObject d){var part=ExternalBoardComponents.select(d,BOARD,DANGER);return ExternalContentCompiler.compile(part.state(),part.boardId()).item();}
    @Test void realMealCompilesAllOutputsAndKeepsSiblingAndAuthorDraft()throws Exception{
        var d=draft();var before=d.deepCopy();var item=compile(d);assertEquals(before,d);
        assertEquals(UUID.fromString("c0a2c178-866a-3387-a6e0-c052c0b61ad6"),item.id());
        var p=item.events().getFirst();assertEquals(EventType.ON_EAT_COMPLETE,p.event());assertFalse(p.accepts(EventType.ON_USE_COMPLETE));
        var effects=p.evaluate(new ExternalCanvasCompilerTest.Context());assertEquals(Set.of("damage","attribute_add","player_behavior"),effects.stream().map(CanvasEventProgram.Effect::operation).collect(java.util.stream.Collectors.toSet()));
        var behavior=effects.stream().filter(e->e.behaviorAction()!=null).findFirst().orElseThrow().behaviorAction();
        assertEquals(item.id(),behavior.rule());assertEquals(BEHAVIOR,behavior.card());assertEquals(300,behavior.duration());assertFalse(behavior.allowed());assertEquals(CanvasPlayerBehavior.Action.SPRINT,behavior.action());
        var safe=ExternalBoardComponents.select(d,BOARD,"ab9b3775-6f0e-4ba1-83ca-de71299aa320");assertTrue(ExternalContentCompiler.compile(safe.state(),safe.boardId()).item().events().isEmpty());
        assertEquals(item,CreatorJson.JSON.fromJson(CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(51,List.of(item)));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)));
    }
    @Test void itemCannotBorrowRuleIdentityOrAcceptAmbiguousModeAndActor()throws Exception{
        var badMode=draft();action(badMode).addProperty("behaviorMode","condition");assertThrows(IllegalArgumentException.class,()->compile(badMode));
        for(String target:List.of("world","self","observer","target")){var d=draft();action(d).addProperty("target",target);var copy=d;assertThrows(IllegalArgumentException.class,()->compile(copy));}
        var json=CreatorJson.JSON.toJsonTree(compile(draft())).getAsJsonObject();
        for(var p:json.getAsJsonArray("events"))for(var n:p.getAsJsonObject().getAsJsonArray("nodes")){
            var effect=n.getAsJsonObject().getAsJsonObject("effect");if(effect!=null&&effect.has("behaviorAction"))effect.getAsJsonObject("behaviorAction").addProperty("rule",UUID.randomUUID().toString());
        }
        assertThrows(IllegalArgumentException.class,()->CreatorJson.JSON.fromJson(json,ItemBlueprint.class).validatePhysicalItem());
    }
    @Test void fractionalAndNonPositiveDurationsFailBeforePublication()throws Exception{
        for(double duration:List.of(0d,-1d,.5d,Double.MAX_VALUE)){var d=draft();action(d).addProperty("behaviorTicks",duration);assertThrows(IllegalArgumentException.class,()->compile(d));}
    }
}

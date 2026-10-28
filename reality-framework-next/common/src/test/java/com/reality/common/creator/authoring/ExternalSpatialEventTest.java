package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.event.EventType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalSpatialEventTest {
    @TempDir Path dir;
    @Test void spatialEventsAreDistinctFromEatingAndLeaveCanRunOutside() {
        for(String event:List.of("enter_range","leave_range")) {
            var doc=document();var trigger=node(board(doc),"trigger");trigger.addProperty("event",event);
            assertThrows(IllegalArgumentException.class,()->item(doc));
            var mount=rangeMount();mount.getAsJsonObject("range").addProperty("mode",event.equals("enter_range")?"enter":"leave");trigger.add("mounts",mount);
            var compiled=item(doc);var p=compiled.events().getFirst();assertNotNull(p.transition());assertNotNull(p.id());assertTrue(compiled.requiresIndividual());
            assertEquals(event.equals("enter_range")?EventType.ON_ENTER_RANGE:EventType.ON_LEAVE_RANGE,p.event());
            assertEquals(compiled,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(compiled),ItemBlueprint.class));
            var outside=new ExternalCanvasCompilerTest.Context(){@Override public CanvasRegion.Position position(String subject){return new CanvasRegion.Position(50,50,50,"minecraft:overworld");}};
            assertEquals(1,p.evaluate(outside).size(),"crossing is validated by sampler, not inside-only gate");
            assertTrue(new CanvasEffectEngine().plan(compiled,p.owner(),p.event(),outside,Map.of(),id->Optional.empty()).isEmpty(),"stateless planner cannot invent spatial events");
            trigger.addProperty("event","eat");assertThrows(IllegalArgumentException.class,()->item(doc));
        }
    }
    @Test void independentRegionsKeepDistinctIdsAndCanDelay() {
        var doc=document();var b=board(doc);var trigger=node(b,"trigger");trigger.addProperty("event","enter_range");
        var mounts=rangeMount();mounts.getAsJsonObject("range").addProperty("mode","enter");trigger.add("mounts",mounts);
        var second=trigger.deepCopy();second.addProperty("id","second");second.getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region").addProperty("maxX",30);b.getAsJsonArray("nodes").add(second);edge(b,"root","second","next");edge(b,"second","effect","next");
        mounts.add("timer",com.google.gson.JsonParser.parseString("{\"enabled\":true,\"mode\":\"delay\",\"unit\":\"tick\",\"ticks\":3,\"exit\":\"cancel\"}"));
        var compiled=item(doc);assertEquals(2,compiled.events().size());assertNotEquals(compiled.events().get(0).id(),compiled.events().get(1).id());assertEquals(1,compiled.events().stream().filter(p->p.delay()!=null).count());
    }
    @Test void v7MigrationIsReadOnlyUntilSaveAndBacksUpExactFile() throws Exception {
        var doc=document();var originalItem=item(doc);String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ItemBlueprintStore.Catalog(7,List.of(originalItem)));
        var path=dir.resolve("creator-items.json");Files.writeString(path,original);var store=new ItemBlueprintStore(dir);assertEquals(original,Files.readString(path));
        var trigger=node(board(doc),"trigger");trigger.addProperty("event","enter_range");var mounts=rangeMount();mounts.getAsJsonObject("range").addProperty("mode","enter");trigger.add("mounts",mounts);var next=item(doc);
        store.save(next,originalItem,i->{});assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());assertEquals(next,new ItemBlueprintStore(dir).find(next.id()).orElseThrow());
        try(var files=Files.list(dir)){var backups=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
    @Test void globalRulesRejectAmbiguousLegacyMountWithoutChangingDraft() {
        var doc=ExternalRuleCompilerTest.document();var b=board(doc);b.addProperty("scope","event");var trigger=node(b,"trigger");trigger.addProperty("event","eat");
        var mounts=rangeMount();mounts.getAsJsonObject("range").addProperty("mode","enter");trigger.add("mounts",mounts);var original=doc.deepCopy();
        assertThrows(IllegalArgumentException.class,()->ExternalRuleCompiler.compile(doc,"daily"));assertEquals(original,doc);
        trigger.addProperty("event","enter_range");var rule=ExternalRuleCompiler.compile(doc,"daily").rule();assertEquals("enter_range",rule.event());assertTrue(rule.mounts().spatialTransition());
        assertEquals(rule,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(rule),ExternalRule.class));
    }
}

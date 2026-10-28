package com.reality.common.creator.authoring;

import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerInventory;
import com.reality.core.creator.trigger.CanvasRegion;

import com.google.gson.*;
import com.reality.core.variable.VariableDomain;
import com.reality.core.id.VariableId;
import java.util.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalPlayerInventoryCompilerTest {
    @TempDir Path root;
    public static JsonObject document(){return JsonParser.parseString("""
      {"privateContent":{"studio":{"variables":[{"id":"inventoryqa:mode","name":"测试模式","domain":"player","initial":0}],"canvas":{"boards":[{
      "id":"inventory-qa","name":"背包测试","nodes":[
      {"id":"root","type":"object","kind":"player","props":{}},
      {"id":"gate","type":"check","priority":10,"mode":"all","conditions":[{"source":"actor","ref":"inventoryqa:mode","op":">","right":"number","value":2}]},
      {"id":"a","type":"effect","effect":"inventory","target":"actor","inventoryProfile":"qa:a"},
      {"id":"b","type":"effect","effect":"inventory","target":"actor","inventoryProfile":"qa:b","inventoryDeath":{"mode":"selected","scope":"list","profiles":["qa:a"],"slots":[0,40],"respectKeepInventory":false}}],
      "edges":[{"from":"root","to":"gate","port":"next"},{"from":"gate","to":"b","port":"yes"},{"from":"gate","to":"a","port":"no"}]}]}}}}
      """).getAsJsonObject();}
    public static JsonObject board(JsonObject d){return d.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    public static StudioDataInput.Context context(Double value){return new StudioDataInput.Context(){
        public boolean available(VariableDomain d){return true;}
        public OptionalDouble variable(VariableDomain d,VariableId id){return value==null?OptionalDouble.empty():OptionalDouble.of(value);}
        public OptionalDouble builtin(VariableDomain d,String key){return OptionalDouble.empty();}
        public CanvasRegion.Position position(String subject){return new CanvasRegion.Position(0,64,0,"minecraft:overworld");}
    };}
    @Test void currentConditionsNotHistoricalAndMissingNotZero(){
        var result=ExternalPlayerInventoryCompiler.compile(document(),"inventory-qa");var rule=result.inventory();
        assertEquals(1,result.definitions().size());assertEquals("qa:b",rule.evaluate(context(3d)).orElseThrow().selection().profile());
        assertEquals("qa:a",rule.evaluate(context(1d)).orElseThrow().selection().profile());assertEquals("qa:a",rule.evaluate(context(null)).orElseThrow().selection().profile());
        assertTrue(rule.evaluate(context(3d)).orElseThrow().selection().death().selects("qa:a","qa:b",0,true));assertTrue(rule.enabled(false).evaluate(context(3d)).isEmpty());
    }
    @Test void dimensionRangeAndMixedOutputAreNotSilentlyIgnored(){
        var d=document();var n=board(d).getAsJsonArray("nodes");n.set(1,JsonParser.parseString("""
          {"id":"gate","type":"range","priority":20,"region":{"subject":"actor","shape":"dimension","origin":"fixed","dimension":"minecraft:the_nether"}}
          """));
        assertEquals("qa:a",ExternalPlayerInventoryCompiler.compile(d,"inventory-qa").inventory().evaluate(context(3d)).orElseThrow().selection().profile());
        n.get(2).getAsJsonObject().addProperty("effect","add");assertThrows(IllegalArgumentException.class,()->ExternalPlayerInventoryCompiler.compile(d,"inventory-qa"));
        var bad=document();board(bad).getAsJsonArray("nodes").get(1).getAsJsonObject().getAsJsonArray("conditions").get(0).getAsJsonObject().addProperty("source","observer");
        assertThrows(IllegalArgumentException.class,()->ExternalPlayerInventoryCompiler.compile(bad,"inventory-qa"));
    }
    @Test void roundTripSwitchAndOtherRuleSavesPreserveBanks()throws Exception{
        var rule=ExternalPlayerInventoryCompiler.compile(document(),"inventory-qa").inventory();var store=new ExternalRuleStore(root);store.save(rule);
        assertEquals(rule,new ExternalRuleStore(root).catalog().inventories().getFirst());
        store.save(rule.enabled(false));assertFalse(new ExternalRuleStore(root).catalog().inventories().getFirst().enabled());
        var other=new CanvasPlayerInventory(UUID.randomUUID(),"另一个",true,rule.nodes());store.save(other);
        assertEquals(2,new ExternalRuleStore(root).catalog().inventories().size());
        assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(28,0,List.of(),List.of(),List.of(),List.of(rule)));
    }
}

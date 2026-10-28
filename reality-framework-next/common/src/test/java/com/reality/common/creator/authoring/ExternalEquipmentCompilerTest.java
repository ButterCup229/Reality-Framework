package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.core.creator.content.ItemBlueprint;

import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalEquipmentCompilerTest {
    @TempDir Path directory;
    static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"eq:p","domain":"player","initial":0}],"canvas":{"boards":[{"id":"direct","name":"条件装备","nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:diamond_chestplate"}},
        {"id":"equip","type":"function","ability":"equipment","enabled":true,"parentId":"root","params":{"slot":"offhand","armor":8,"toughness":3,"knockbackResistance":0.2,"blocking":true,"reduction":0.75,"durabilityCost":2}},
        {"id":"on","type":"trigger","event":"equip"},{"id":"off","type":"trigger","event":"unequip"},{"id":"tick","type":"trigger","event":"equipment_tick"},
        {"id":"one","type":"effect","effect":"add","target":"actor","ref":"eq:p","value":1},
        {"id":"two","type":"effect","effect":"add","target":"actor","ref":"eq:p","value":2},
        {"id":"three","type":"effect","effect":"add","target":"actor","ref":"eq:p","value":3},
        {"id":"block","type":"effect","effect":"add","target":"actor","ref":"eq:p","value":4}],
        "edges":[{"from":"root","to":"equip","port":"next","mount":true},{"from":"equip","to":"on","port":"next"},{"from":"equip","to":"off","port":"next"},{"from":"equip","to":"tick","port":"next"},{"from":"on","to":"one","port":"next"},{"from":"off","to":"two","port":"next"},{"from":"tick","to":"three","port":"next"},{"from":"equip","to":"block","port":"block"}]}]}}}}
        """).getAsJsonObject();}
    static class Context extends ExternalCanvasCompilerTest.Context {
        boolean active=true;
        @Override public OptionalDouble builtin(VariableDomain domain,String key){return key.equals("equipment_active")?OptionalDouble.of(active?1:0):OptionalDouble.empty();}
    }
    @Test void equipmentHasTypedUnclampedValuesAndDistinctGuardedEvents(){
        var doc=document();var item=item(doc);var c=new Context();var e=item.resolve(c).capabilities().equipment();
        assertEquals(8,e.armor());assertEquals(3,e.toughness());assertTrue(e.activeIn("offhand"));assertFalse(e.activeIn("chest"));assertTrue(e.shield());assertTrue(item.requiresIndividual());assertEquals(4,item.events().size());
        var events=List.of(EventType.ON_EQUIP,EventType.ON_UNEQUIP,EventType.ON_EQUIPMENT_TICK,EventType.ON_BLOCK);
        for(int n=0;n<events.size();n++){var effects=effects(item,c,events.get(n));assertEquals(1,effects.size());assertEquals(n+1,effects.getFirst().value());}
        c.active=false;for(var event:events)assertTrue(effects(item,c,event).isEmpty(),"invalid slot pauses equipment output");
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        node(board(doc),"equip").getAsJsonObject("params").addProperty("armor",-500);assertEquals(-500,item(doc).capabilities().equipment().armor());
    }
    @Test void presentEquipmentIgnoresLegacySwitchAndStillRejectsBadParameters(){
        var doc=document();var expected=item(doc);var equipment=node(board(doc),"equip");equipment.addProperty("enabled",false);assertEquals(expected,item(doc));
        equipment.getAsJsonObject("params").addProperty("slot","invented");assertThrows(IllegalArgumentException.class,()->item(doc));
        equipment.getAsJsonObject("params").addProperty("slot","head");node(board(doc),"on").addProperty("event","eat");assertThrows(IllegalArgumentException.class,()->item(doc));
    }
    @Test void v9ReadIsUnchangedAndFirstEquipmentSaveKeepsExactBackup()throws Exception{
        var old=item(ExternalDirectTriggerTest.document());String original="{\"format\":9,\"items\":["+com.reality.common.creator.schema.CreatorJson.JSON.toJson(old)+"]}";var path=directory.resolve("creator-items.json");Files.writeString(path,original);
        var store=new ItemBlueprintStore(directory);assertEquals(original,Files.readString(path));assertNull(store.find(old.id()).orElseThrow().capabilities().equipment());
        var next=item(document());store.save(next,old,d->{});assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());assertEquals(next,new ItemBlueprintStore(directory).find(next.id()).orElseThrow());
        try(var paths=Files.list(directory)){var backups=paths.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
}

package com.reality.common.creator.authoring;

import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.common.creator.content.ItemDefinitionProjection;
import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.core.creator.content.ItemBlueprint;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalItemTimeBudgetTest {
    public static JsonObject document(){return JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"test:score","name":"次数","domain":"player","initial":0}],"canvas":{"boards":[{"id":"item-budget","form":"held","name":"计时物品","nodes":[
        {"id":"root","type":"object","kind":"item","name":"物品","props":{"appearance":"minecraft:stick"}},
        {"id":"use","type":"function","parentId":"root","ability":"use_air","enabled":true,"params":{}},
        {"id":"t","type":"trigger","event":"use_air","mounts":{"budget":{"enabled":true,"id":"test:charge","name":"储量","value":{"mode":"pause_ready","scope":"player","unit":"tick","interval":10,"increment":1,"threshold":1,"capacity":2,"cost":1,"initial":0}}}},
        {"id":"out","type":"effect","effect":"add","target":"actor","ref":"test:score","value":1}],
        "edges":[{"from":"root","to":"use","port":"next","mount":true},{"from":"root","to":"t","port":"next"},{"from":"t","to":"out","port":"next"}]}]}}}}
        """).getAsJsonObject();}
    public static JsonObject board(JsonObject doc){return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();}
    public static JsonObject node(JsonObject doc,String id){return board(doc).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("id").getAsString().equals(id)).findFirst().orElseThrow();}
    public static ItemBlueprint compile(JsonObject doc){return ExternalContentCompiler.compile(doc,"item-budget").item();}
    @Test void publishUsesBoundCreditWithoutCreatingDatabaseValuesOrChangingDraft(){
        var doc=document();var before=doc.deepCopy();var product=ExternalContentCompiler.compile(doc,"item-budget");var item=product.item();
        assertEquals(before,doc);assertEquals(1,item.budgets().size());assertTrue(item.requiresIndividual());assertEquals(1,product.definitions().size());
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(30,List.of(item)));
        assertDoesNotThrow(()->new ItemBlueprintStore.Catalog(31,List.of(item)));
        assertThrows(IllegalArgumentException.class,()->new ItemDefinitionSnapshotStore.Entry(8,ItemDefinitionSnapshotStore.fingerprint(item),item.id(),item));
        var source=ItemAuthoringSourceStore.create(item.id(),doc,"item-budget",item);assertEquals(ItemAuthoringSourceStore.FORMAT,source.format());
        assertEquals(item,compile(source.document()));
        var publicView=ItemDefinitionProjection.create(item);assertTrue(ItemDefinitionProjection.isPublic(publicView));
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJson(publicView).contains("test:charge"));
    }
    @Test void legacyEmptyOptionalFieldDoesNotChangeSnapshotBytesOrHash(){
        var doc=document();node(doc,"t").remove("mounts");var old=compile(doc);
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(old).getAsJsonObject().has("timeBudgets"));assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(old).getAsJsonObject().has("budgets"));
        String hash=ItemDefinitionSnapshotStore.fingerprint(old);var restored=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(old),ItemBlueprint.class);
        assertEquals(hash,ItemDefinitionSnapshotStore.fingerprint(restored));assertEquals(old.toString(),restored.toString());
        assertDoesNotThrow(()->new ItemDefinitionSnapshotStore.Entry(8,hash,old.id(),restored));
    }
    @Test void sameEntryReferencesWorkButWrongOwnerRolesAndUnsupportedClocksFail(){
        var doc=document();var out=node(doc,"out");out.addProperty("ref","timer:test:charge");out.addProperty("value",.5);
        assertDoesNotThrow(()->compile(doc));out.addProperty("target","target");assertThrows(RuntimeException.class,()->compile(doc));
        out.addProperty("target","actor");out.addProperty("ref","timer:test:missing");assertThrows(RuntimeException.class,()->compile(doc));
        out.addProperty("ref","test:charge");assertThrows(RuntimeException.class,()->compile(doc));
        var combo=document();node(combo,"t").add("events",JsonParser.parseString("[\"use_air\",\"attack\"]"));node(combo,"t").addProperty("eventMode","all");assertDoesNotThrow(()->compile(combo));
        node(combo,"t").addProperty("eventMode","any");assertDoesNotThrow(()->compile(combo));
        var periodic=document();node(periodic,"t").addProperty("event","tick");assertThrows(RuntimeException.class,()->compile(periodic));
    }
    @Test void changingOnlyABudgetChangesBehaviorSignatureAndCopiesRetainBinding(){
        var doc=document();var first=compile(doc);node(doc,"t").getAsJsonObject("mounts").getAsJsonObject("budget").getAsJsonObject("value").addProperty("cost",.5);
        var changed=compile(doc);assertNotEquals(first.canvas().nodes().getFirst().behaviorSignature(),changed.canvas().nodes().getFirst().behaviorSignature());
        assertNotEquals(ItemDefinitionSnapshotStore.fingerprint(first),ItemDefinitionSnapshotStore.fingerprint(changed));
    }
}

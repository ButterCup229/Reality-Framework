package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.core.creator.content.ItemBlueprint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ItemBlueprintStoreTest {
    @TempDir Path dir;
    ItemBlueprint renamed(ItemBlueprint item){return new ItemBlueprint(item.id(),"可食泥土",item.appearance(),"",new ItemBlueprint.Capabilities(new ItemBlueprint.Food(-12,1234,200,true,false)));}
    @Test void createsNothingUntilSaveAndPersistsTypedCapabilities() throws Exception {
        var path=dir.resolve("world/reality/data");var store=new ItemBlueprintStore(path);assertFalse(Files.exists(path));
        var item=renamed(ItemBlueprint.create());store.save(item,null,i->{});
        assertEquals(item,new ItemBlueprintStore(path).find(item.id()).orElseThrow());assertTrue(Files.exists(path.resolve("creator-items.json")));
    }
    @Test void compareAndSwapProtectsOtherCreators() throws Exception {
        var store=new ItemBlueprintStore(dir);var item=ItemBlueprint.create();store.save(item,null,i->{});var changed=renamed(item);store.save(changed,item,i->{});
        assertThrows(IllegalStateException.class,()->store.save(item,item,i->{}));assertEquals(changed,new ItemBlueprintStore(dir).find(item.id()).orElseThrow());
    }
    @Test void unrelatedItemEditDoesNotInvalidateDraft() throws Exception {
        var store=new ItemBlueprintStore(dir);var a=ItemBlueprint.create();var b=ItemBlueprint.create();store.save(a,null,i->{});store.save(b,null,i->{});store.save(renamed(a),a,i->{});assertEquals(2,store.catalog().items().size());
    }
    @Test void validationFailurePreservesDiskAndMemory() throws Exception {
        var store=new ItemBlueprintStore(dir);var a=ItemBlueprint.create();store.save(a,null,i->{});String before=Files.readString(dir.resolve("creator-items.json"));
        assertThrows(IllegalArgumentException.class,()->store.save(renamed(a),a,i->{throw new IllegalArgumentException("invalid carrier");}));assertEquals(before,Files.readString(dir.resolve("creator-items.json")));assertEquals(a,store.find(a.id()).orElseThrow());
    }
    @Test void corruptOrUnknownFileIsNeverOverwritten() throws Exception {
        for(String data:List.of("broken","null","{\"format\":999,\"items\":[]}","{\"format\":1}")) {
            Files.writeString(dir.resolve("creator-items.json"),data);assertThrows(java.io.IOException.class,()->new ItemBlueprintStore(dir));assertEquals(data,Files.readString(dir.resolve("creator-items.json")));
        }
    }
    @Test void duplicateIdentityAndCatalogBudgetRejected(){var a=ItemBlueprint.create();assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(1,List.of(a,a)));assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(1,java.util.stream.IntStream.range(0,129).mapToObj(i->ItemBlueprint.create()).toList()));}
    @Test void giantInputRemainsIntact() throws Exception {String data="x".repeat(256001);Files.writeString(dir.resolve("creator-items.json"),data);assertThrows(java.io.IOException.class,()->new ItemBlueprintStore(dir));assertEquals(data,Files.readString(dir.resolve("creator-items.json")));}
    @Test void failedDiskReplacementDoesNotPublishMemory() throws Exception {
        var store=new ItemBlueprintStore(dir);
        Files.createDirectories(dir.resolve("creator-items.json"));Files.writeString(dir.resolve("creator-items.json/blocker"),"keep");
        assertThrows(java.io.IOException.class,()->store.save(ItemBlueprint.create(),null,i->{}));assertTrue(store.catalog().items().isEmpty());assertEquals("keep",Files.readString(dir.resolve("creator-items.json/blocker")));
    }
    @Test void saveDoesNotOverwriteOtherTemporaryFiles() throws Exception {
        Files.writeString(dir.resolve("creator-items.json.tmp"),"belongs to another operation");
        var store=new ItemBlueprintStore(dir);store.save(ItemBlueprint.create(),null,i->{});
        assertEquals("belongs to another operation",Files.readString(dir.resolve("creator-items.json.tmp")));
    }
    @Test void v1ReadDoesNotWriteAndFirstV4SavePreservesExactBackup() throws Exception {
        var item=ItemBlueprint.create();var tree=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(item).getAsJsonObject();tree.remove("states");tree.remove("initialValues");tree.remove("layout");
        String original="{\"format\":1,\"items\":["+tree+"]}";var path=dir.resolve("creator-items.json");Files.writeString(path,original);
        var store=new ItemBlueprintStore(dir);assertEquals(item,store.find(item.id()).orElseThrow());assertEquals(original,Files.readString(path));
        try(var files=Files.list(dir)){assertEquals(1,files.count());}
        store.save(renamed(item),item,i->{});assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());
        try(var files=Files.list(dir)){var backups=files.filter(p->p.getFileName().toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
    @Test void statesAndInitialValuesRoundTripWithoutLosingInheritance() throws Exception {
        var a=ItemBlueprint.create();var state=com.reality.core.creator.content.ItemState.create();
        var item=new ItemBlueprint(a.id(),a.name(),a.appearance(),a.description(),a.capabilities(),List.of(state),Map.of("test:charge",12d));
        var store=new ItemBlueprintStore(dir);store.save(item,null,i->{});assertEquals(item,new ItemBlueprintStore(dir).find(item.id()).orElseThrow());
    }
    @Test void v5ReadOnlyLoadAndV6CombinationUpgradePreserveOriginal() throws Exception {
        var doc=ExternalDirectTriggerTest.document();var item=ExternalDirectTriggerTest.item(doc);
        String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ItemBlueprintStore.Catalog(5,List.of(item)));
        var path=dir.resolve("creator-items.json");Files.writeString(path,original);var store=new ItemBlueprintStore(dir);
        assertEquals(original,Files.readString(path));try(var files=Files.list(dir)){assertEquals(1,files.count());}
        var trigger=ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger");
        trigger.add("events",com.google.gson.JsonParser.parseString("[\"eat\",\"attack\"]"));trigger.addProperty("eventMode","all");
        var next=ExternalDirectTriggerTest.item(doc);store.save(next,item,i->{});assertEquals(ItemBlueprintStore.FORMAT,store.catalog().format());
        assertEquals(next,new ItemBlueprintStore(dir).find(item.id()).orElseThrow());
        try(var files=Files.list(dir)){var backup=files.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backup.size());assertEquals(original,Files.readString(backup.getFirst()));}
    }
}

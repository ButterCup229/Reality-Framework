package com.reality.common.creator.content;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;
import static com.reality.common.creator.authoring.ExternalObjectPeriodicWindowTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ObjectPeriodicWindowStoreTest {
    @TempDir Path directory;
    private static <T> T format(T value,Class<T> type,int version){var json=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(value).getAsJsonObject();json.addProperty("format",version);return com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,type);}
    private static <T> void rejectsOld(T value,Class<T> type,int previous){
        assertEquals(value,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(value),type));
        assertThrows(RuntimeException.class,()->format(value,type,previous));
    }
    private static String seed(Path path,Object value)throws Exception{Files.createDirectories(path.getParent());String bytes="\r\n "+com.reality.common.creator.schema.CreatorJson.JSON.toJson(value)+" \r\n";Files.writeString(path,bytes);return bytes;}
    private static void backup(Path file,String original)throws Exception{
        try(var paths=Files.list(file.getParent())){var backups=paths.filter(p->p.toString().endsWith(".backup")).toList();assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));}
    }
    private static void disabled(JsonObject trigger){trigger.getAsJsonObject("mounts").getAsJsonObject("window").addProperty("enabled",false);}

    @Test void everyCompiledEnvelopeRejectsSingleClockWindowHiddenInPreviousFormat(){
        var held=item(itemDocument());var placed=placed(blockDocument());var ground=item(groundDocument());var entity=entity(entityDocument());
        for(var item:List.of(held,placed,ground))rejectsOld(new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(item)),ItemBlueprintStore.Catalog.class,24);
        rejectsOld(new EntityBlueprintStore.Catalog(EntityBlueprintStore.FORMAT,List.of(entity)),EntityBlueprintStore.Catalog.class,7);
        String hash=ItemDefinitionSnapshotStore.fingerprint(held);rejectsOld(new ItemDefinitionSnapshotStore.Entry(ItemDefinitionSnapshotStore.FORMAT,hash,held.id(),held),ItemDefinitionSnapshotStore.Entry.class,2);
        var block=placed.placements().values().iterator().next();var blockTarget=new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",37,placed.id(),block.id());
        rejectsOld(new BlockInstanceOverrideStore.Entry(BlockInstanceOverrideStore.FORMAT,blockTarget,4,block),BlockInstanceOverrideStore.Entry.class,2);
        var entityTarget=new EntityInstanceOverrideStore.Locator(UUID.randomUUID(),entity.id());
        rejectsOld(new EntityInstanceOverrideStore.Entry(EntityInstanceOverrideStore.FORMAT,entityTarget,4,entity),EntityInstanceOverrideStore.Entry.class,2);
    }

    @Test void selfContainedAuthorSourcesAlsoNeedNewVersionButRetainExactDocuments(){
        var itemDoc=itemDocument();var item=item(itemDoc);var before=itemDoc.deepCopy();
        var itemSource=ItemAuthoringSourceStore.create(item.id(),itemDoc,"direct",item);
        rejectsOld(itemSource,ItemAuthoringSourceStore.Source.class,2);assertEquals(before,itemDoc);
        var groundDoc=groundDocument();var ground=item(groundDoc);before=groundDoc.deepCopy();
        rejectsOld(ItemAuthoringSourceStore.create(ground.id(),groundDoc,"direct",ground),ItemAuthoringSourceStore.Source.class,2);assertEquals(before,groundDoc);
        var entityDoc=entityDocument();var entity=entity(entityDoc);before=entityDoc.deepCopy();
        var entitySource=EntityAuthoringSourceStore.create(entity.id(),entityDoc,"entity-content",entity);
        rejectsOld(entitySource,EntityAuthoringSourceStore.Source.class,2);assertEquals(before,entityDoc);
        var blockDoc=blockDocument();var placed=placed(blockDoc);var block=placed.placements().values().iterator().next();before=blockDoc.deepCopy();
        var blockSource=BlockAuthoringSourceStore.create(placed.id(),blockDoc,"place-test",block,Map.of());
        rejectsOld(blockSource,BlockAuthoringSourceStore.Source.class,3);assertEquals(before,blockDoc);
    }

    @Test void previousItemCatalogReadIsPureAndFirstSaveBacksUpOriginalBytes()throws Exception{
        var oldDoc=itemDocument();disabled(node(board(oldDoc),"trigger"));var old=item(oldDoc);var next=item(itemDocument());
        var file=directory.resolve("creator-items.json");String original=seed(file,new ItemBlueprintStore.Catalog(24,List.of(old)));var timestamp=Files.getLastModifiedTime(file);
        var store=new ItemBlueprintStore(directory);assertEquals(24,store.catalog().format());assertEquals(original,Files.readString(file));assertEquals(timestamp,Files.getLastModifiedTime(file));
        try(var paths=Files.list(directory)){assertEquals(1,paths.count());}
        store.save(next,old,ignored->{});assertEquals(ItemBlueprintStore.FORMAT,new ItemBlueprintStore(directory).catalog().format());backup(file,original);
        store.save(next,next,ignored->{});backup(file,original);
    }

    @Test void previousEntityCatalogReadIsPureAndFirstSaveBacksUpOriginalBytes()throws Exception{
        var oldDoc=entityDocument();disabled(node(board(oldDoc),"event"));var old=entity(oldDoc);var next=entity(entityDocument());
        var file=directory.resolve("creator-entities.json");String original=seed(file,new EntityBlueprintStore.Catalog(7,List.of(old)));var timestamp=Files.getLastModifiedTime(file);
        var store=new EntityBlueprintStore(directory);assertEquals(7,store.catalog().format());assertEquals(original,Files.readString(file));assertEquals(timestamp,Files.getLastModifiedTime(file));
        store.save(next,old);assertEquals(EntityBlueprintStore.FORMAT,new EntityBlueprintStore(directory).catalog().format());backup(file,original);
        store.save(next,next);backup(file,original);
    }

    @Test void immutableVersionTwoSnapshotRemainsUntouchedWhileNewClockUsesNewHash()throws Exception{
        var oldDoc=itemDocument();disabled(node(board(oldDoc),"trigger"));var old=item(oldDoc);String oldHash=ItemDefinitionSnapshotStore.fingerprint(old);
        var file=directory.resolve("item-definition-snapshots").resolve(oldHash+".json");String original=seed(file,new ItemDefinitionSnapshotStore.Entry(2,oldHash,old.id(),old));
        var store=new ItemDefinitionSnapshotStore(directory);assertEquals(old,store.find(oldHash).orElseThrow());assertEquals(oldHash,store.save(old));assertEquals(original,Files.readString(file));
        var next=item(itemDocument());String nextHash=store.save(next);assertNotEquals(oldHash,nextHash);assertEquals(original,Files.readString(file));
        var nextFile=file.resolveSibling(nextHash+".json");assertEquals(ItemDefinitionSnapshotStore.FORMAT,JsonParser.parseString(Files.readString(nextFile)).getAsJsonObject().get("format").getAsInt());
        assertEquals(next,new ItemDefinitionSnapshotStore(directory).find(nextHash).orElseThrow());
        try(var paths=Files.list(file.getParent())){assertEquals(2,paths.count());}
    }
}

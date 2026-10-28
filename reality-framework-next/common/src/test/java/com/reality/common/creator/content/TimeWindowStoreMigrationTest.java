package com.reality.common.creator.content;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalDirectTriggerTest;
import com.reality.common.creator.authoring.ExternalEntityCompilerTest;
import com.reality.common.creator.authoring.ExternalTimeWindowTest;

import com.reality.core.creator.trigger.CanvasTimeWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Loading old catalogs is read-only; the first save keeps their exact bytes. */
class TimeWindowStoreMigrationTest {
    @TempDir Path directory;
    private void backupEquals(String original) throws Exception {
        try(var files=Files.list(directory)) {
            var backups=files.filter(p->p.toString().endsWith(".backup")).toList();
            assertEquals(1,backups.size());assertEquals(original,Files.readString(backups.getFirst()));
        }
    }
    @Test void itemV19UpgradesOnlyOnWindowSaveAndKeepsLegacyBehavior() throws Exception {
        var doc=ExternalDirectTriggerTest.document();var old=ExternalDirectTriggerTest.item(doc);
        String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ItemBlueprintStore.Catalog(19,List.of(old)));
        var file=directory.resolve("creator-items.json");Files.writeString(file,original);
        var store=new ItemBlueprintStore(directory);
        assertEquals(19,store.catalog().format());assertNull(store.find(old.id()).orElseThrow().events().getFirst().timeWindow());
        assertEquals(original,Files.readString(file));
        ExternalDirectTriggerTest.node(ExternalDirectTriggerTest.board(doc),"trigger").add("mounts",ExternalTimeWindowTest.window());
        var updated=ExternalDirectTriggerTest.item(doc);store.save(updated,old,i->{});
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(19,List.of(updated)));
        var restored=new ItemBlueprintStore(directory);
        assertEquals(ItemBlueprintStore.FORMAT,restored.catalog().format());assertEquals(updated,restored.find(old.id()).orElseThrow());
        assertEquals(new CanvasTimeWindow(22000,2000),restored.find(old.id()).orElseThrow().events().getFirst().timeWindow());
        backupEquals(original);store.save(updated,updated,i->{});backupEquals(original);
    }
    @Test void entityV3FirstSaveBacksUpWithoutChangingExistingValuesOrIdentity() throws Exception {
        var doc=ExternalEntityCompilerTest.document();var old=ExternalContentCompiler.compile(doc,"entity-content").entity();
        String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new EntityBlueprintStore.Catalog(3,List.of(old)));
        var file=directory.resolve("creator-entities.json");Files.writeString(file,original);
        var store=new EntityBlueprintStore(directory);assertEquals(original,Files.readString(file));assertEquals(3,store.catalog().format());
        store.save(old,old);var restored=new EntityBlueprintStore(directory);
        assertEquals(EntityBlueprintStore.FORMAT,restored.catalog().format());assertEquals(old,restored.find(old.id()).orElseThrow());
        backupEquals(original);store.save(old,old);backupEquals(original);
    }
}

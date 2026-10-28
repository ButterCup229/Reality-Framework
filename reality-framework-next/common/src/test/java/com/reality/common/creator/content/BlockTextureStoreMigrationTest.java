package com.reality.common.creator.content;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalPlacementCompilerTest;

import com.reality.core.creator.content.ItemBlueprint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static com.reality.common.creator.authoring.ExternalAssetCompilerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class BlockTextureStoreMigrationTest {
    @TempDir Path directory;

    @Test void firstBlockTextureSaveUpgradesV21AndPreservesExactOldFile() throws Exception {
        var doc=document(image("PNG"),"image/png");root(doc).addProperty("kind","block");
        root(doc).getAsJsonObject("props").addProperty("appearance","minecraft:stone");
        root(doc).getAsJsonObject("props").remove("textureAsset");
        var old=ExternalContentCompiler.compile(doc,"held").item();
        String original=com.reality.common.creator.schema.CreatorJson.JSON.toJson(new ItemBlueprintStore.Catalog(21,List.of(old)));
        var file=directory.resolve("creator-items.json");Files.writeString(file,original);
        var store=new ItemBlueprintStore(directory);assertEquals(21,store.catalog().format());assertEquals(original,Files.readString(file));
        root(doc).getAsJsonObject("props").addProperty("textureAsset","image");
        var prepared=ExternalAssetCompiler.prepare(doc,"held");
        var updated=ExternalContentCompiler.compile(doc,"held",ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared))).item();
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(21,List.of(updated)));
        var legacy=com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(new ItemBlueprintStore.Catalog(22,List.of(updated))).getAsJsonObject();legacy.addProperty("format",21);
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(legacy,ItemBlueprintStore.Catalog.class));
        store.save(updated,old,value->{});
        assertEquals(ItemBlueprintStore.FORMAT,new ItemBlueprintStore(directory).catalog().format());
        assertEquals(updated,new ItemBlueprintStore(directory).find(old.id()).orElseThrow());
        try(var files=Files.list(directory)){
            var backups=files.filter(p->p.getFileName().toString().endsWith(".backup")).toList();
            assertEquals(1,backups.size());assertTrue(backups.getFirst().getFileName().toString().startsWith("creator-items-v21-"));
            assertEquals(original,Files.readString(backups.getFirst()));
        }
        store.save(updated,updated,value->{});
        try(var files=Files.list(directory)){assertEquals(1,files.filter(p->p.toString().endsWith(".backup")).count());}
    }

    @Test void oldVersionCannotHideBlockTexturesOnlyInPlacementsOrGround() throws Exception {
        var doc=ExternalPlacementCompilerTest.document();var library=new com.google.gson.JsonArray();library.add(asset("image","texture","image/png",image("PNG")));
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").add("assets",library);
        ExternalPlacementCompilerTest.board(doc).getAsJsonArray("nodes").get(2).getAsJsonObject().getAsJsonObject("props").addProperty("textureAsset","image");
        var prepared=ExternalAssetCompiler.prepare(doc,"place-test");
        var item=ExternalContentCompiler.compile(doc,"place-test",ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared))).item();
        assertNull(item.resolve(null).visualAsset());
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(21,List.of(item)));
        var ground=item.placements().values().iterator().next().canvas();
        var groundOnly=new ItemBlueprint(item.id(),item.name(),item.appearance(),item.description(),item.capabilities(),item.states(),item.initialValues(),item.layout(),null,List.of(),java.util.Map.of(),ground);
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(21,List.of(groundOnly)));
    }
}

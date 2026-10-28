package com.reality.common.creator.content;

import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class ItemBlueprintVisualBudgetTest {
    @TempDir Path directory;
    private static VisualAssetReference texture(int number,int width,int height) {
        String hash=String.format(java.util.Locale.ROOT,"%064x",number);
        return new VisualAssetReference("item_texture","reality:external/"+"b".repeat(64)+"/"+hash+".png",hash,width,height);
    }
    private static CanvasItemProgram canvas(List<VisualAssetReference> textures) {
        if(textures.isEmpty())return null;var nodes=new ArrayList<CanvasItemProgram.Node>();
        for(int i=0;i<textures.size();i++)nodes.add(new CanvasItemProgram.Node(UUID.randomUUID(),"image "+i,"minecraft:apple",null,
                true,List.of(),0,i+1<textures.size()?List.of(new CanvasItemProgram.Edge(i+1,true)):List.of(),null,null,null,textures.get(i)));
        return new CanvasItemProgram(nodes);
    }
    private static ItemBlueprint item(UUID id,List<VisualAssetReference> held,List<VisualAssetReference> ground) {
        return new ItemBlueprint(id,"texture budget","minecraft:apple","",ItemBlueprint.Capabilities.empty(),List.of(),Map.of(),Map.of(),canvas(held),List.of(),Map.of(),canvas(ground));
    }
    private static ItemBlueprintStore.Catalog catalog(ItemBlueprint...items) {
        return new ItemBlueprintStore.Catalog(ItemBlueprintStore.FORMAT,List.of(items));
    }
    private static ItemBlueprint placed(ItemBlueprint item,List<VisualAssetReference> textures) {
        var blockTextures=textures.stream().map(t->new VisualAssetReference(VisualAssetReference.BLOCK_TEXTURE,t.resource(),t.hash(),t.width(),t.height())).toList();
        var block=new BlockBlueprint(UUID.randomUUID(),canvas(blockTextures),Map.of(),Map.of());
        return new ItemBlueprint(item.id(),item.name(),item.appearance(),item.description(),item.capabilities(),item.states(),item.initialValues(),item.layout(),item.canvas(),item.events(),Map.of(UUID.randomUUID(),block),item.ground());
    }

    @Test void placedFlowsShareTheSamePixelAndCountBudgetWithHeldAndGround() {
        var full=texture(1,4096,4096);var held=item(UUID.randomUUID(),List.of(full),List.of());
        assertDoesNotThrow(()->catalog(placed(held,List.of(full))));
        assertTrue(assertThrows(IllegalArgumentException.class,()->catalog(placed(held,List.of(texture(2,1,1))))).getMessage().contains("累计解码像素"));
        assertTrue(assertThrows(IllegalArgumentException.class,()->catalog(placed(held,List.of(texture(1,4096,4095))))).getMessage().contains("尺寸不一致"));
        var many=IntStream.range(0,com.reality.common.creator.assets.VisualAssetBudget.MAX_VISUAL_ASSETS).mapToObj(i->texture(i,1,1)).toList();
        var allowed=placed(item(UUID.randomUUID(),List.of(many.getFirst()),List.of()),many);
        assertDoesNotThrow(()->catalog(allowed));
        var oneMore=placed(item(UUID.randomUUID(),List.of(texture(128,1,1)),List.of()),many);
        assertTrue(assertThrows(IllegalArgumentException.class,()->catalog(oneMore)).getMessage().contains("128"));
    }

    @Test void failedPlacedTextureBudgetLeavesOldCatalogAndBytesUntouched() throws Exception {
        var store=new ItemBlueprintStore(directory);var original=item(UUID.randomUUID(),List.of(texture(1,4096,4096)),List.of());
        store.save(original,null,value->{});String before=Files.readString(directory.resolve("creator-items.json"));
        assertThrows(IllegalArgumentException.class,()->store.save(placed(original,List.of(texture(2,1,1))),original,value->{}));
        assertEquals(before,Files.readString(directory.resolve("creator-items.json")));assertEquals(original,store.find(original.id()).orElseThrow());
    }

    @Test void deduplicatesContentAcrossHeldGroundAndItemsButRejectsConflictingDimensions() {
        var full=texture(1,4096,4096);
        var anotherBundle=new VisualAssetReference(full.category(),full.resource().replace("b".repeat(64),"c".repeat(64)),full.hash(),full.width(),full.height());
        var repeated=item(UUID.randomUUID(),List.of(full,anotherBundle),List.of(full));
        assertDoesNotThrow(()->catalog(repeated,item(UUID.randomUUID(),List.of(anotherBundle),List.of(full))));
        var mismatch=item(UUID.randomUUID(),List.of(full),List.of(texture(1,4096,4095)));
        assertTrue(assertThrows(IllegalArgumentException.class,()->catalog(mismatch)).getMessage().contains("尺寸不一致"));
        var extra=item(UUID.randomUUID(),List.of(texture(2,1,1)),List.of());
        assertTrue(assertThrows(IllegalArgumentException.class,()->catalog(repeated,extra)).getMessage().contains("累计解码像素"));
    }

    @Test void distinctImageCountIsSharedByBothFormsAndAllowsExactBoundary() {
        var allowed=IntStream.range(0,com.reality.common.creator.assets.VisualAssetBudget.MAX_VISUAL_ASSETS).mapToObj(i->texture(i,1,1)).toList();
        var id=UUID.randomUUID();assertDoesNotThrow(()->catalog(item(id,allowed,List.of(allowed.getFirst()))));
        var oneMore=item(id,allowed,List.of(texture(com.reality.common.creator.assets.VisualAssetBudget.MAX_VISUAL_ASSETS,1,1)));
        assertTrue(assertThrows(IllegalArgumentException.class,()->catalog(oneMore)).getMessage().contains("128"));
        var encoded=com.reality.common.creator.schema.CreatorJson.JSON.toJson(Map.of("format",ItemBlueprintStore.FORMAT,"items",List.of(oneMore)));
        assertThrows(RuntimeException.class,()->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(encoded,ItemBlueprintStore.Catalog.class));
    }

    @Test void failedPixelBudgetSavePreservesPublishedCatalogAndFile() throws Exception {
        var store=new ItemBlueprintStore(directory);var id=UUID.randomUUID();var full=texture(1,4096,4096);
        var original=item(id,List.of(full),List.of());store.save(original,null,value->{});
        var file=directory.resolve("creator-items.json");String before=Files.readString(file);
        var oversized=item(id,List.of(full),List.of(texture(2,1,1)));
        assertThrows(IllegalArgumentException.class,()->store.save(oversized,original,value->{}));
        assertEquals(before,Files.readString(file));assertEquals(original,store.find(id).orElseThrow());
        assertEquals(original,new ItemBlueprintStore(directory).find(id).orElseThrow());
        try(var files=Files.list(directory)){assertEquals(1,files.count(),"budget refusal creates no temporary output");}
    }
}

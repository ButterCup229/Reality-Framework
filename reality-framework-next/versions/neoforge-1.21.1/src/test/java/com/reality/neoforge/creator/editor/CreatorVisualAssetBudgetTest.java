package com.reality.neoforge.creator.editor;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasItemProgram;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CreatorVisualAssetBudgetTest {
    private static VisualAssetReference ref(String category,int id,int size){
        var hash=String.format("%064x",id);
        return new VisualAssetReference(category,"reality:external/"+"a".repeat(64)+"/"+hash+".png",hash,size,size);
    }
    private static CanvasItemProgram flow(String type,VisualAssetReference ref){
        return new CanvasItemProgram(List.of(new CanvasItemProgram.Node(UUID.randomUUID(),"root",type,null,true,List.of(),0,List.of(),null,null,null,ref)));
    }
    private static ItemBlueprint item(VisualAssetReference ref){
        return new ItemBlueprint(UUID.randomUUID(),"item","minecraft:apple","",ItemBlueprint.Capabilities.empty(),List.of(),Map.of(),Map.of(),flow("minecraft:apple",ref));
    }
    private static EntityBlueprint entity(VisualAssetReference ref){
        var flow=flow("minecraft:pig",ref);
        return new EntityBlueprint(UUID.randomUUID(),"entity","minecraft:pig",flow,Map.of(flow.nodes().getFirst().id(),EntityBlueprint.Properties.defaults()),Map.of());
    }
    @Test void itemsEntitiesAndSavedInstanceOverlaysShareOnePublicationBudget(){
        var items=List.of(item(ref(VisualAssetReference.ITEM_TEXTURE,1,16)));
        var entities=List.of(entity(ref(VisualAssetReference.ENTITY_TEXTURE,2,64)));
        var overlays=new ArrayList<VisualAssetReference>();
        for(int i=3;i<=128;i++)overlays.add(ref(VisualAssetReference.BLOCK_TEXTURE,i,16));
        var snapshot=CreatorWorkbenchService.collectCatalogVisualAssets(items,entities,overlays);assertEquals(128,snapshot.size());
        overlays.add(ref(VisualAssetReference.BLOCK_TEXTURE,129,16));
        assertThrows(IllegalArgumentException.class,()->CreatorWorkbenchService.collectCatalogVisualAssets(items,entities,overlays));
        assertEquals(128,snapshot.size());assertThrows(UnsupportedOperationException.class,()->snapshot.clear());
    }
    @Test void crossCatalogPixelLimitAndConflictingHashDimensionsFailBeforePublication(){
        var items=List.of(item(ref(VisualAssetReference.ITEM_TEXTURE,1,4096)));
        assertThrows(IllegalArgumentException.class,()->CreatorWorkbenchService.collectCatalogVisualAssets(items,List.of(entity(ref(VisualAssetReference.ENTITY_TEXTURE,2,16))),List.of()));
        assertThrows(IllegalArgumentException.class,()->CreatorWorkbenchService.collectCatalogVisualAssets(items,List.of(entity(ref(VisualAssetReference.ENTITY_TEXTURE,1,16))),List.of()));
        // Byte identity shares the catalog content budget, not a promise of one GPU representation.
        assertEquals(2,CreatorWorkbenchService.collectCatalogVisualAssets(items,List.of(entity(ref(VisualAssetReference.ENTITY_TEXTURE,1,4096))),List.of()).size());
    }
    @Test void removingEntityTextureActuallyRemovesItFromPublishedTemplateReferences(){
        var item=item(ref(VisualAssetReference.ITEM_TEXTURE,1,16));var textured=entity(ref(VisualAssetReference.ENTITY_TEXTURE,2,64));
        assertEquals(2,CreatorWorkbenchService.collectCatalogVisualAssets(List.of(item),List.of(textured),List.of()).size());
        assertEquals(Set.of(item.canvas().nodes().getFirst().visualAsset()),CreatorWorkbenchService.collectCatalogVisualAssets(List.of(item),List.of(entity(null)),List.of()));
    }
}

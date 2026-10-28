package com.reality.common.creator.content;
import com.reality.common.creator.assets.AssetPayloads;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.assets.TextureAnimationPng;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalAssetCompilerTest;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalEntityCompilerTest;
import com.reality.core.creator.appearance.TextureAnimation;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class P4TexturePipelineTest {
    @Test void animationIdentityIncludesTimingAndAuthorRoundTrip()throws Exception{
        var doc=ExternalAssetCompilerTest.document(ExternalAssetCompilerTest.image("PNG"),"image/png");
        var asset=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("assets").get(0).getAsJsonObject();
        asset.add("animation",JsonParser.parseString("{\"frameWidth\":3,\"frameHeight\":1,\"ticks\":[1,3]}"));
        var prepared=ExternalAssetCompiler.prepare(doc,"held");var refs=ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared));var ref=refs.values().iterator().next();
        assertEquals(new TextureAnimation(3,1,List.of(1,3)),ref.animation());
        var bytes=prepared.assetsByHash().get(ref.hash()).bytes();assertEquals(ref.animation(),TextureAnimationPng.read(bytes,3,2));
        assertDoesNotThrow(()->AssetPayloads.validatePublishedItemPng(bytes,3,2));
        var product=ExternalContentCompiler.compile(doc,"held",refs);var source=ItemAuthoringSourceStore.create(product.id(),doc,"held",product.item(),refs);
        assertEquals(source,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(source),ItemAuthoringSourceStore.Source.class));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(41,List.of(product.item())));
        asset.getAsJsonObject("animation").getAsJsonArray("ticks").set(0,new JsonPrimitive(2));assertNotEquals(prepared.references(),ExternalAssetCompiler.prepare(doc,"held").references());
        assertEquals(1,ref.animation().frame(2));assertEquals(0,ref.animation().frame(4));
    }
    @Test void independentNativeLayerIsPublishedRetainedAndTypeChecked()throws Exception{
        var doc=ExternalEntityCompilerTest.document();var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");
        studio.add("assets",ExternalAssetCompilerTest.document(ExternalAssetCompilerTest.image("PNG"),"image/png").getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("assets").deepCopy());
        var root=ExternalEntityCompilerTest.board(doc).getAsJsonArray("nodes").get(0).getAsJsonObject();root.getAsJsonObject("props").addProperty("appearance","minecraft:sheep");root.getAsJsonObject("props").addProperty("layerTexture_wool","image");
        var prepared=ExternalAssetCompiler.prepare(doc,"entity-content");var refs=ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared));var entity=ExternalContentCompiler.compile(doc,"entity-content",refs).entity();
        assertEquals(Set.copyOf(refs.values()),entity.visualAssets());assertTrue(entity.properties().values().stream().anyMatch(p->p.visual().layerTextures().containsKey("wool")));
        var source=EntityAuthoringSourceStore.create(entity.id(),doc,"entity-content",entity,refs);assertEquals(source,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(source),EntityAuthoringSourceStore.Source.class));
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(18,List.of(entity)));
        root.getAsJsonObject("props").addProperty("appearance","minecraft:zombie");assertThrows(IllegalArgumentException.class,()->ExternalContentCompiler.compile(doc,"entity-content",refs));
    }
}

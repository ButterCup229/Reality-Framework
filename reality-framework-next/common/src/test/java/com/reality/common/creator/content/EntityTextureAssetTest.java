package com.reality.common.creator.content;
import com.reality.common.creator.assets.AssetPayloads;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalContentCompiler;

import com.reality.core.creator.appearance.VisualAssetReference;
import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import javax.imageio.ImageIO;
import static com.reality.common.creator.authoring.ExternalAssetCompilerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class EntityTextureAssetTest {
    @Test void entityPngAndJpegAreNormalizedAndRetainOnlyControlledCategoryAndPixels() throws Exception {
        for (String format : new String[]{"PNG", "JPEG"}) {
            var doc = document(image(format), "image/" + format.toLowerCase());
            root(doc).addProperty("kind", "entity"); root(doc).getAsJsonObject("props").addProperty("appearance", "minecraft:pig");
            var original = doc.deepCopy(); var prepared = ExternalAssetCompiler.prepare(doc, "held");
            assertEquals(original, doc); assertEquals(1, prepared.references().size());
            assertEquals(VisualAssetReference.ENTITY_TEXTURE, prepared.categories().values().iterator().next());
            var image = prepared.assetsByHash().values().iterator().next(); var bytes = image.bytes();
            AssetPayloads.validatePublishedEntityPng(bytes, 3, 2);
            AssetPayloads.validatePublishedPng(bytes, 3, 2, VisualAssetReference.ENTITY_TEXTURE);
            assertArrayEquals(bytes, image.bytes()); assertEquals(image.hash(), AssetPayloads.sha256(bytes));
            var binding = ExternalContentCompiler.assetReferences(prepared, PublishedAssetStore.plan(prepared)).values().iterator().next();
            assertEquals(VisualAssetReference.ENTITY_TEXTURE, binding.category());
            assertTrue(binding.resource().matches("reality:external/[a-f0-9]{64}/" + image.hash() + "\\.png"));
        }
    }

    @Test void entityAlphaDoesNotGenerateItemGeometryAndCannotBeRelabeledToSkipItemSafety() throws Exception {
        byte[] png = checkerboard(); var doc = document(png, "image/png"); root(doc).addProperty("kind", "entity");
        var prepared = ExternalAssetCompiler.prepare(doc, "held"); var reference = prepared.references().keySet().iterator().next();
        AssetPayloads.validatePublishedEntityPng(prepared.assetsByHash().values().iterator().next().bytes(), 128, 128);
        assertThrows(IllegalArgumentException.class, () -> AssetPayloads.validatePublishedItemPng(png, 128, 128));
        assertThrows(IllegalArgumentException.class, () -> new AssetBundle(prepared.assetsByHash(), prepared.references(), prepared.boardIds()));
        assertThrows(IllegalArgumentException.class, () -> new AssetBundle(prepared.assetsByHash(), prepared.references(), prepared.boardIds(), Map.of(reference, VisualAssetReference.BLOCK_TEXTURE)));
        var item = root(doc).deepCopy(); item.addProperty("id", "item"); item.addProperty("kind", "item");
        boards(doc).get(0).getAsJsonObject().getAsJsonArray("nodes").add(item);
        assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(doc, "held"), "shared library ID still checks item geometry");
        item.getAsJsonObject("props").addProperty("textureAsset", "copy"); assets(doc).add(asset("copy", "texture", "image/png", png));
        assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(doc, "held"), "same bytes under another ID cannot bypass item geometry");
    }

    @Test void identicalEntityAndItemPixelsRetainStrongerValidationWithoutDuplicatingPayload() throws Exception {
        var doc = document(image("PNG"), "image/png"); root(doc).addProperty("kind", "entity");
        var item = root(doc).deepCopy(); item.addProperty("id", "item"); item.addProperty("kind", "item");
        item.getAsJsonObject("props").addProperty("textureAsset", "copy");
        boards(doc).get(0).getAsJsonObject().getAsJsonArray("nodes").add(item);
        assets(doc).add(asset("copy", "texture", "image/png", image("PNG")));
        var prepared = ExternalAssetCompiler.prepare(doc, "held");
        assertEquals(1, prepared.assetsByHash().size()); assertEquals(2, prepared.references().size());
        assertEquals(java.util.Set.of(VisualAssetReference.ENTITY_TEXTURE, VisualAssetReference.ITEM_TEXTURE), java.util.Set.copyOf(prepared.categories().values()));
    }

    @Test void entityValidationStillRejectsPathsWebpCorruptionAndWrongDimensions() throws Exception {
        for (String source : new String[]{"C:\\textures\\pig.png", "file:///C:/textures/pig.png", "https://example.invalid/pig.png", "data:image/webp;base64,AAAA"}) {
            var doc = document(image("PNG"), "image/png"); root(doc).addProperty("kind", "entity");
            assets(doc).get(0).getAsJsonObject().addProperty("data", source);
            assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(doc, "held"));
        }
        byte[] png = image("PNG");
        assertThrows(IllegalArgumentException.class, () -> AssetPayloads.validatePublishedEntityPng(png, 2, 3));
        png[png.length - 1] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> AssetPayloads.validatePublishedEntityPng(png, 3, 2));
        assertThrows(IllegalArgumentException.class, () -> AssetPayloads.validatePublishedPng(image("PNG"), 3, 2, "entity_model"));
    }

    private static byte[] checkerboard() throws Exception {
        var image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) if ((x + y) % 2 == 0) image.setRGB(x, y, 0xffffffff);
        var output = new ByteArrayOutputStream(); assertTrue(ImageIO.write(image, "PNG", output)); image.flush(); return output.toByteArray();
    }
}

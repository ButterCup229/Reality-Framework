package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetPayloads;
import com.reality.common.creator.assets.AssetBundle;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.zip.CRC32;
import static org.junit.jupiter.api.Assertions.*;

public class ExternalAssetCompilerTest {
    public static JsonObject document(byte[] image, String mime) {
        var doc = JsonParser.parseString("""
            {"privateContent":{"studio":{"assets":[],"canvas":{"boards":[
            {"id":"held","ownerId":"owner","form":"held","nodes":[
            {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:apple","textureAsset":"image"}}
            ],"edges":[]}]}}}}
            """).getAsJsonObject();
        assets(doc).add(asset("image", "texture", mime, image)); return doc;
    }
    public static JsonArray assets(JsonObject doc) { return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("assets"); }
    public static JsonArray boards(JsonObject doc) { return doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards"); }
    public static JsonObject root(JsonObject doc) { return boards(doc).get(0).getAsJsonObject().getAsJsonArray("nodes").get(0).getAsJsonObject(); }
    public static JsonObject asset(String id, String kind, String mime, byte[] bytes) {
        var asset = new JsonObject(); asset.addProperty("id", id); asset.addProperty("name", "../只是名称.png");
        asset.addProperty("kind", kind); asset.addProperty("data", "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(bytes)); return asset;
    }
    public static byte[] image(String format) throws Exception {
        var image = new BufferedImage(3, 2, format.equals("JPEG") ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 2; y++) for (int x = 0; x < 3; x++) image.setRGB(x, y, 0xff4477bb);
        var out = new ByteArrayOutputStream(); assertTrue(ImageIO.write(image, format, out)); image.flush(); return out.toByteArray();
    }

    @Test void pngAndJpegBecomeVerifiedImmutablePngWithoutChangingDraft() throws Exception {
        for (String format : new String[]{"PNG", "JPEG"}) {
            var doc = document(image(format), "image/" + format.toLowerCase()); var before = doc.deepCopy();
            var prepared = ExternalAssetCompiler.prepare(doc, "held");
            assertEquals(before, doc); assertEquals(1, prepared.assetsByHash().size()); assertEquals(1, prepared.references().size());
            var asset = prepared.assetsByHash().values().iterator().next();
            assertEquals(AssetPayloads.Format.PNG, asset.format()); assertEquals("image/png", asset.mimeType());
            assertEquals(3, asset.width()); assertEquals(2, asset.height());
            assertEquals(asset.hash(), AssetPayloads.sha256(asset.bytes()));
            var copy = asset.bytes(); copy[0] = 0; assertNotEquals(0, asset.bytes()[0]);
            assertEquals(137, asset.bytes()[0] & 255);
        }
    }
    @Test void includesIndependentGroundButNotOtherContentOrUnusedLibraryAssets() throws Exception {
        var doc = document(image("PNG"), "image/png");
        assets(doc).add(asset("model-unused", "model", "application/octet-stream", "not a model".getBytes(StandardCharsets.UTF_8)));
        var ground = boards(doc).get(0).deepCopy().getAsJsonObject(); ground.addProperty("id", "ground"); ground.addProperty("form", "ground"); boards(doc).add(ground);
        var unrelated = ground.deepCopy(); unrelated.addProperty("id", "other"); unrelated.addProperty("ownerId", "elsewhere");
        unrelated.getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").addProperty("modelAsset", "model-unused"); boards(doc).add(unrelated);
        var prepared = ExternalAssetCompiler.prepare(doc, "held");
        assertEquals(1, prepared.assetsByHash().size()); assertEquals(2, prepared.references().size());
        assertEquals(java.util.List.of("held", "ground"), prepared.boardIds());
        ground.addProperty("inheritBoardId", "held"); ground.getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").addProperty("modelAsset", "stale-unreferenced");
        assertEquals(1, ExternalAssetCompiler.prepare(doc, "held").references().size());
    }
    @Test void missingDuplicatesKindMismatchAndUnsupportedFormatsAreRejected() throws Exception {
        var original = document(image("PNG"), "image/png");
        var missing = original.deepCopy(); assets(missing).remove(0); assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(missing, "held"));
        var duplicate = original.deepCopy(); assets(duplicate).add(assets(duplicate).get(0).deepCopy()); assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(duplicate, "held"));
        var model = original.deepCopy(); root(model).getAsJsonObject("props").addProperty("modelAsset", "image");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(model, "held")).getMessage().contains("GLB"));
        var webp = document(image("PNG"), "image/webp");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(webp, "held")).getMessage().contains("WebP"));
        var kind = original.deepCopy(); assets(kind).get(0).getAsJsonObject().addProperty("kind", "model"); assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(kind, "held"));
        var external = original.deepCopy(); assets(external).get(0).getAsJsonObject().addProperty("data", "https://example.invalid/image.png");
        assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(external, "held"));
        assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(document(image("JPEG"), "image/png"), "held"));
    }
    @Test void corruptPngApngOversizedHeaderAndTrailingJpegAreRejectedBeforePixelUse() throws Exception {
        var png = image("PNG"); var bad = png.clone(); bad[bad.length - 1] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(document(bad, "image/png"), "held"));
        var huge = png.clone(); ByteBuffer.wrap(huge).putInt(16, 5000); var crc = new CRC32(); crc.update(huge, 12, 17); ByteBuffer.wrap(huge).putInt(29, (int) crc.getValue());
        assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(document(huge, "image/png"), "held"));
        var apng = new ByteArrayOutputStream(); apng.write(png, 0, 33); apng.write(chunk("acTL", ByteBuffer.allocate(8).putInt(2).putInt(0).array())); apng.write(png, 33, png.length - 33);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(document(apng.toByteArray(), "image/png"), "held")).getMessage().contains("APNG"));
        var jpeg = image("JPEG"); var multi = new ByteArrayOutputStream(); multi.write(jpeg); multi.write(jpeg);
        assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(document(multi.toByteArray(), "image/jpeg"), "held"));
        assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(document(Arrays.copyOf(jpeg, jpeg.length - 2), "image/jpeg"), "held"));
    }
    @Test void inputEncodingAndPixelOutputLimitsAreEnforced() throws Exception {
        var oversized = document(new byte[AssetPayloads.MAX_INPUT_BYTES + 1], "image/png");
        assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(oversized, "held"));
        var invalid = document(image("PNG"), "image/png"); assets(invalid).get(0).getAsJsonObject().addProperty("data", "data:image/png;base64,!!!!");
        assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(invalid, "held"));
        // Exercise the exact seekable ImageIO output boundary without an expensive megapixel fixture.
        var type = Arrays.stream(AssetPayloads.class.getDeclaredClasses()).filter(c -> c.getSimpleName().equals("BoundedImageOutput")).findFirst().orElseThrow();
        var constructor = type.getDeclaredConstructor(int.class); constructor.setAccessible(true);
        try (var output = (javax.imageio.stream.ImageOutputStream) constructor.newInstance(8192)) {
            output.write(new byte[8192]); assertEquals(8192, output.length());
            assertThrows(java.io.IOException.class, () -> output.write(1));
            assertThrows(java.io.IOException.class, () -> output.seek(8193));
            output.seek(0); output.write(1); assertEquals(8192, output.length());
        }
    }
    @Test void preparedManifestCannotIncludeUnreferencedOrMissingAssets() throws Exception {
        var prepared = ExternalAssetCompiler.prepare(document(image("PNG"), "image/png"), "held");
        assertThrows(IllegalArgumentException.class, () -> new AssetBundle(prepared.assetsByHash(), Map.of(), prepared.boardIds()));
        assertThrows(IllegalArgumentException.class, () -> new AssetBundle(Map.of(), prepared.references(), prepared.boardIds()));
        assertThrows(IllegalArgumentException.class, () -> new AssetBundle(prepared.assetsByHash(), prepared.references(), prepared.boardIds(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new AssetBundle(prepared.assetsByHash(), prepared.references(), prepared.boardIds(),
                Map.of(prepared.references().keySet().iterator().next(), "entity_model")));
    }
    @Test void publishedPngValidationPreservesBytesAndChecksExactDimensionsAndEncoding() throws Exception {
        byte[] png = ExternalAssetCompiler.prepare(document(image("PNG"), "image/png"), "held").assetsByHash().values().iterator().next().bytes();
        byte[] original = png.clone();
        AssetPayloads.validatePublishedItemPng(png, 3, 2); assertArrayEquals(original, png);
        assertThrows(IllegalArgumentException.class, () -> AssetPayloads.validatePublishedItemPng(png, 2, 3));
        assertThrows(IllegalArgumentException.class, () -> AssetPayloads.validatePublishedItemPng(image("JPEG"), 3, 2));
        byte[] corrupt = png.clone(); corrupt[corrupt.length - 1] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> AssetPayloads.validatePublishedItemPng(corrupt, 3, 2));
        assertThrows(IllegalArgumentException.class, () -> AssetPayloads.validatePublishedItemPng(new byte[AssetPayloads.MAX_OUTPUT_BYTES + 1], 3, 2));
    }
    @Test void compressedAlphaCheckerboardIsRejectedBeforeGeneratedItemGeometryExplodes() throws Exception {
        var pixels = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) if ((x + y) % 2 == 0) pixels.setRGB(x, y, 0xffffffff);
        var out = new ByteArrayOutputStream(); assertTrue(ImageIO.write(pixels, "PNG", out)); pixels.flush();
        byte[] png = out.toByteArray(); assertTrue(png.length < 10_000);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(document(png, "image/png"), "held")).getMessage().contains("透明边界"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> AssetPayloads.validatePublishedItemPng(png, 128, 128)).getMessage().contains("透明边界"));
    }
    @Test void duplicateColorMetadataAndCumulativeDecodeBudgetAreRejected() throws Exception {
        byte[] png = image("PNG"); var out = new ByteArrayOutputStream(); out.write(png, 0, 33);
        byte[] gamma = chunk("gAMA", ByteBuffer.allocate(4).putInt(45455).array()); out.write(gamma); out.write(gamma); out.write(png, 33, png.length - 33);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ExternalAssetCompiler.prepare(document(out.toByteArray(), "image/png"), "held")).getMessage().contains("重复"));
        // Tiny fixture exercises the pre-allocation aggregate guard without decoding a huge image.
        var decode = AssetPayloads.class.getDeclaredMethod("decodeTexture", JsonObject.class, long.class); decode.setAccessible(true);
        var failure = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> decode.invoke(null, asset("image", "texture", "image/png", png), 5L));
        assertInstanceOf(IllegalArgumentException.class, failure.getCause()); assertTrue(failure.getCause().getMessage().contains("累计解码像素"));
    }
    @Test void identicalImagesReferencedByDifferentIdsProduceOnePublishedPayload() throws Exception {
        var doc = document(image("PNG"), "image/png"); assets(doc).add(asset("image-copy", "texture", "image/png", image("PNG")));
        var second = root(doc).deepCopy(); second.addProperty("id", "second"); second.getAsJsonObject("props").addProperty("textureAsset", "image-copy");
        boards(doc).get(0).getAsJsonObject().getAsJsonArray("nodes").add(second);
        var prepared = ExternalAssetCompiler.prepare(doc, "held"); assertEquals(1, prepared.assetsByHash().size()); assertEquals(2, prepared.references().size());
    }
    private static byte[] chunk(String type, byte[] data) throws Exception {
        var out = new ByteArrayOutputStream(); out.write(ByteBuffer.allocate(4).putInt(data.length).array()); var name = type.getBytes(StandardCharsets.US_ASCII);
        out.write(name); out.write(data); var crc = new CRC32(); crc.update(name); crc.update(data); out.write(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array()); return out.toByteArray();
    }
}

package com.reality.common.creator.assets;

import com.google.gson.JsonObject;
import com.reality.common.creator.authoring.ExternalAssetCompilerTest;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class AssetPayloadCompatibilityTest {
    private static void same(LegacyAssetPayloadFixture.PreparedAsset old, AssetPayloads.PreparedAsset current) {
        assertEquals(old.hash(), current.hash());
        assertArrayEquals(old.bytes(), current.bytes());
        assertEquals(old.width(), current.width());
        assertEquals(old.height(), current.height());
        assertEquals(old.mimeType(), current.mimeType());
        assertEquals(old.extension(), current.extension());
        assertEquals(old.animation(), current.animation());
    }

    @Test void normalizedPngAndJpegAreByteIdenticalForBothGeometryPolicies() throws Exception {
        for (String format : new String[]{"PNG", "JPEG"}) {
            var asset=ExternalAssetCompilerTest.asset("image", "texture", "image/"+format.toLowerCase(), ExternalAssetCompilerTest.image(format));
            var unchanged=asset.deepCopy();
            for (boolean geometry : new boolean[]{true, false}) {
                same(LegacyAssetPayloadFixture.decodeTexture(asset, 100, geometry), AssetPayloads.decodeTexture(asset, 100, geometry));
            }
            assertEquals(unchanged, asset);
        }
    }

    @Test void modelAlphaAndWhiteTextureKeepExactOutputBytes() throws Exception {
        same(LegacyAssetPayloadFixture.modelWhiteTexture(), AssetPayloads.modelWhiteTexture());
        var asset=ExternalAssetCompilerTest.asset("image", "texture", "image/png", ExternalAssetCompilerTest.image("PNG"));
        var old=LegacyAssetPayloadFixture.decodeModelTexture(asset, 100);
        var current=AssetPayloads.decodeModelTexture(asset, 100);
        for(String mode:new String[]{"BLEND","OPAQUE","MASK"}) {
            same(LegacyAssetPayloadFixture.modelAlpha(old,mode,0.5,0.5), AssetPayloads.modelAlpha(current,mode,0.5,0.5));
        }
    }

    private static java.util.List<String> causeChain(Throwable error) {
        var result=new ArrayList<String>();
        for(var e=error;e!=null;e=e.getCause())result.add(e.getClass().getName()+": "+e.getMessage());
        return result;
    }

    @Test void rejectedInputsKeepSpecificExceptionAndValidationPrecedence() throws Exception {
        var valid=ExternalAssetCompilerTest.asset("image", "texture", "image/png", ExternalAssetCompilerTest.image("PNG"));
        var samples=new ArrayList<JsonObject>();
        samples.add(new JsonObject());
        var kind=valid.deepCopy();kind.addProperty("kind","model");samples.add(kind);
        var url=valid.deepCopy();url.addProperty("data","https://example.invalid/texture.png");samples.add(url);
        var broken=valid.deepCopy();broken.addProperty("data","data:image/png;base64,broken");samples.add(broken);
        var wrongType=valid.deepCopy();wrongType.addProperty("name",123);samples.add(wrongType);
        samples.add(valid);
        for(var asset:samples) {
            // The last sample deliberately fails the decode-pixel budget.
            var old=assertThrows(RuntimeException.class,()->LegacyAssetPayloadFixture.decodeTexture(asset,0,true));
            var actual=assertThrows(old.getClass(),()->AssetPayloads.decodeTexture(asset,0,true));
            assertEquals(causeChain(old),causeChain(actual));
        }
    }

    @Test void modelPreparationPreservesBytesAndValidatesUsageBeforeBudget() {
        var mesh=GltfModelCompilerTest.compile(GltfModelCompilerTest.gltf());
        var calls=new ArrayList<PublishedMesh>();
        var prepared=AssetPayloads.prepareModel(mesh,calls::add,AssetPayloads.MAX_PIXELS);
        assertEquals(java.util.List.of(mesh),calls);
        assertArrayEquals(mesh.encode(),prepared.asset().bytes());
        assertEquals(mesh.materials().stream().mapToLong(m->(long)m.width()*m.height()).sum(),prepared.decodedPixels());
        var expected=new IllegalArgumentException("authored pane rejected");
        assertSame(expected,assertThrows(IllegalArgumentException.class,()->AssetPayloads.prepareModel(mesh,m->{throw expected;},-1)));
        assertEquals("模型和贴图总解码容量超限",assertThrows(IllegalArgumentException.class,()->AssetPayloads.prepareModel(mesh,m->{},-1)).getMessage());
    }
}

package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.GltfModelCompilerTest;
import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.assets.PublishedMesh;
import com.reality.core.creator.content.ItemBlueprint;
import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalAssetCompilerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalAppearanceModulesTest {
    @Test void unifiedCardMatchesLegacyPairWithoutChangingTheDocument()throws Exception{
        var legacy=GltfModelCompilerTest.document();
        mount(legacy,"model","{\"inventory\":\"mesh\",\"held\":\"\"}");
        mount(legacy,"texture","{\"inventory\":\"image\",\"ground\":\"\"}");
        var unified=GltfModelCompilerTest.document();
        mount(unified,"appearance","{\"modelInventory\":\"mesh\",\"modelHeld\":\"\",\"textureInventory\":\"image\",\"textureGround\":\"\"}");
        String before=unified.toString();
        assertEquals(compile(legacy),compile(unified));assertEquals(before,unified.toString());
    }
    @Test void modelAndTextureComposeWithoutAnAdditionalActivationSwitch()throws Exception{
        var d=GltfModelCompilerTest.document();root(d).getAsJsonObject("props").remove("modelAsset");
        mount(d,"model","{\"inventory\":\"mesh\",\"rotationY\":30}");mount(d,"texture","{\"inventory\":\"image\"}");
        var expected=compile(d);
        var nodes=boards(d).get(0).getAsJsonObject().getAsJsonArray("nodes");
        for(var raw:nodes)if(raw.getAsJsonObject().has("ability"))raw.getAsJsonObject().addProperty("enabled",false);
        var before=d.deepCopy();assertEquals(expected,compile(d));assertEquals(before,d);
        var prepared=ExternalAssetCompiler.prepare(d,"held");
        var ref=new AssetBundle.Reference("held","root","modelAsset","mesh");
        var mesh=PublishedMesh.decode(prepared.assetsByHash().get(prepared.references().get(ref)).bytes());
        nodes.get(2).getAsJsonObject().getAsJsonObject("params").addProperty("inventory","");
        var noTexture=ExternalAssetCompiler.prepare(d,"held");
        var original=PublishedMesh.decode(noTexture.assetsByHash().get(noTexture.references().get(ref)).bytes());
        assertEquals(original.parts(),mesh.parts(),"Texture selection must preserve model geometry and transform");
        assertNotEquals(original.materials(),mesh.materials(),"Texture card overrides the material");
    }
    static void mount(JsonObject doc,String ability,String params){
        var b=boards(doc).get(0).getAsJsonObject();var n=JsonParser.parseString("{\"id\":\""+ability+"\",\"type\":\"function\",\"ability\":\""+ability+"\",\"parentId\":\"root\",\"enabled\":true,\"params\":"+params+"}");
        b.getAsJsonArray("nodes").add(n);b.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"root\",\"to\":\""+ability+"\",\"port\":\"next\",\"mount\":true}"));
    }
    static ItemBlueprint compile(JsonObject d){var prepared=ExternalAssetCompiler.prepare(d,"held");return ExternalContentCompiler.compile(d,"held",ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared))).item();}
    @Test void threePositionsCanInheritOverrideOrExplicitlyClear()throws Exception{
        var d=document(image("PNG"),"image/png");assets(d).add(asset("other","texture","image/jpeg",image("JPEG")));
        root(d).getAsJsonObject("props").remove("textureAsset");mount(d,"texture","{\"inventory\":\"image\",\"held\":\"other\",\"ground\":\"\"}");
        var before=d.deepCopy();var item=compile(d);var r=item.resolve(new ExternalCanvasCompilerTest.Context());
        assertNotNull(r.visualAsset());assertNotEquals(r.visualAsset(),r.capabilities().visuals().hand());assertNull(r.capabilities().visuals().select("ground",r.visualAsset()));assertEquals(before,d);
        assertEquals(item,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(item),ItemBlueprint.class));
        var p=boards(d).get(0).getAsJsonObject().getAsJsonArray("nodes").get(1).getAsJsonObject().getAsJsonObject("params");p.addProperty("held","$inherit");p.addProperty("ground","$inherit");
        assertNull(compile(d).resolve(null).capabilities().visuals());
    }
    @Test void handOnlyModelAndInventoryTextureAreBothPackaged()throws Exception{
        var d=GltfModelCompilerTest.document();root(d).getAsJsonObject("props").remove("modelAsset");
        mount(d,"model","{\"inventory\":\"\",\"held\":\"mesh\",\"ground\":\"$inherit\",\"rotationY\":32.5,\"modelAnimation\":-1,\"animationRate\":10}");mount(d,"texture","{\"inventory\":\"image\",\"held\":\"$inherit\",\"ground\":\"$inherit\"}");
        var item=compile(d);var view=item.resolve(null);assertFalse(view.visualAsset().model());assertTrue(view.capabilities().visuals().hand().model());
        assertEquals(2,item.canvas().nodes().stream().flatMap(n->n.assets().stream()).distinct().count());
    }
    @Test void unrelatedUnfinishedCardDoesNotBlockSelectedContent()throws Exception{
        var d=document(image("PNG"),"image/png");var unrelated=boards(d).get(0).deepCopy().getAsJsonObject();unrelated.addProperty("id","elsewhere");unrelated.addProperty("ownerId","another");unrelated.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"bad\",\"type\":\"function\",\"ability\":\"model\",\"enabled\":true}"));boards(d).add(unrelated);assertNotNull(compile(d));
    }
    @Test void handOnlyModelWithItsOwnTextureDoesNotRequireInventoryModel()throws Exception{
        var d=GltfModelCompilerTest.document();root(d).getAsJsonObject("props").remove("modelAsset");root(d).getAsJsonObject("props").remove("textureAsset");
        mount(d,"model","{\"inventory\":\"\",\"held\":\"mesh\"}");mount(d,"texture","{\"inventory\":\"\",\"held\":\"image\"}");
        var view=compile(d).resolve(null);assertNull(view.visualAsset());assertTrue(view.capabilities().visuals().hand().model());
    }
    @Test void visualModulesNeverBecomeEventBranches()throws Exception{
        var d=document(image("PNG"),"image/png");mount(d,"texture","{\"inventory\":\"image\"}");boards(d).get(0).getAsJsonObject().getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"texture\",\"to\":\"root\",\"port\":\"next\"}"));assertThrows(IllegalArgumentException.class,()->compile(d));
    }
}

package com.reality.common.creator.assets;

import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalAssetCompilerTest;
import com.reality.common.creator.graph.DraftFields;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalEntityCompilerTest;
import com.reality.common.creator.authoring.ExternalPlacementCompilerTest;
import com.reality.common.creator.content.EntityAuthoringSourceStore;
import com.reality.common.creator.content.EntityBlueprintStore;
import com.reality.common.creator.content.ItemAuthoringSourceStore;
import com.reality.common.creator.content.ItemBlueprintStore;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.ItemBlueprint;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class GltfModelCompilerTest {
    @TempDir Path directory;
    public static JsonObject gltf(){
        var data=ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
        for(float v:new float[]{0,0,0,1,0,0,0,1,0})data.putFloat(v);
        return JsonParser.parseString("""
            {"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],
             "nodes":[{"mesh":0}],"meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}],
             "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"}],
             "bufferViews":[{"buffer":0,"byteLength":36}],"buffers":[{"byteLength":36,"uri":"data:application/octet-stream;base64,%s"}]}
            """.formatted(Base64.getEncoder().encodeToString(data.array()))).getAsJsonObject();
    }
    public static JsonObject asset(JsonObject gltf){var a=new JsonObject();a.addProperty("id","mesh");a.addProperty("kind","model");a.addProperty("name","triangle.gltf");a.addProperty("data","data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(gltf.toString().getBytes(StandardCharsets.UTF_8)));return a;}
    public static JsonObject document()throws Exception{
        var doc=ExternalAssetCompilerTest.document(ExternalAssetCompilerTest.image("PNG"),"image/png");
        ExternalAssetCompilerTest.root(doc).getAsJsonObject("props").remove("textureAsset");
        ExternalAssetCompilerTest.root(doc).getAsJsonObject("props").addProperty("modelAsset","mesh");
        doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("assets").add(asset(gltf()));return doc;
    }
    public static PublishedMesh compile(JsonObject gltf){return GltfModelCompiler.compile(asset(gltf),new JsonObject(),"item",null);}
    @Test void staticGeometryAndPurePublicRoundTrip(){
        var mesh=compile(gltf());assertEquals(1,mesh.parts().size());assertEquals(36,mesh.parts().getFirst().vertices().size());
        assertEquals(-.5,mesh.parts().getFirst().vertices().getFirst());assertEquals(mesh,PublishedMesh.decode(mesh.encode()));
        assertFalse(new String(mesh.encode(),StandardCharsets.UTF_8).contains("triangle.gltf"));
    }
    public static int accessor(JsonObject doc,String type,int width,int component,double... values){
        int size=component==5123?2:4;var bytes=ByteBuffer.allocate(values.length*size).order(ByteOrder.LITTLE_ENDIAN);
        for(double value:values)if(component==5123)bytes.putShort((short)value);else bytes.putFloat((float)value);
        var buffers=doc.getAsJsonArray("buffers");int buffer=buffers.size();var b=new JsonObject();b.addProperty("byteLength",bytes.capacity());b.addProperty("uri","data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(bytes.array()));buffers.add(b);
        var views=doc.getAsJsonArray("bufferViews");int view=views.size();var v=new JsonObject();v.addProperty("buffer",buffer);v.addProperty("byteLength",bytes.capacity());views.add(v);
        var accessors=doc.getAsJsonArray("accessors");int id=accessors.size();var a=new JsonObject();a.addProperty("bufferView",view);a.addProperty("componentType",component);a.addProperty("count",values.length/width);a.addProperty("type",type);accessors.add(a);return id;
    }
    public static JsonObject animated(boolean skinned){
        var doc=gltf();int target=0;
        if(skinned){
            var nodes=doc.getAsJsonArray("nodes");nodes.get(0).getAsJsonObject().addProperty("skin",0);nodes.add(new JsonObject());doc.getAsJsonArray("scenes").get(0).getAsJsonObject().getAsJsonArray("nodes").add(1);target=1;
            var attrs=doc.getAsJsonArray("meshes").get(0).getAsJsonObject().getAsJsonArray("primitives").get(0).getAsJsonObject().getAsJsonObject("attributes");
            attrs.addProperty("JOINTS_0",accessor(doc,"VEC4",4,5123,0,0,0,0,0,0,0,0,0,0,0,0));attrs.addProperty("WEIGHTS_0",accessor(doc,"VEC4",4,5126,1,0,0,0,1,0,0,0,1,0,0,0));
            doc.add("skins",JsonParser.parseString("[{\"joints\":[1]}]"));
        }
        int input=accessor(doc,"SCALAR",1,5126,0,1),output=accessor(doc,"VEC3",3,5126,0,0,0,1,0,0);
        doc.add("animations",JsonParser.parseString("[{\"channels\":[{\"sampler\":0,\"target\":{\"node\":"+target+",\"path\":\"translation\"}}],\"samplers\":[{\"input\":"+input+",\"output\":"+output+"}]}]"));return doc;
    }
    @Test void nodeAndSkinAnimationsShareBoundedImmutableFrames(){
        for(boolean skin:List.of(false,true)){
            var doc=animated(skin);var before=doc.deepCopy();var mesh=compile(doc);
            assertEquals(before,doc);assertEquals(20,mesh.motion().frames().size());assertEquals(1,mesh.motion().duration());
            assertEquals(-.5,mesh.frame(0).parts().getFirst().vertices().getFirst(),.00001);
            assertEquals(0,mesh.frame(10).parts().getFirst().vertices().getFirst(),.00001);
            assertEquals(mesh,PublishedMesh.decode(mesh.encode()));
        }
    }
    @Test void selectedPoseAndInvalidAnimationAreExplicit(){
        var doc=animated(false);var props=new JsonObject();props.addProperty("modelAnimation",-1);assertNull(GltfModelCompiler.compile(asset(doc),props,"item",null).motion());
        props.addProperty("modelAnimation",9);assertThrows(IllegalArgumentException.class,()->GltfModelCompiler.compile(asset(doc),props,"item",null));
        var sampler=doc.getAsJsonArray("animations").get(0).getAsJsonObject().getAsJsonArray("samplers").get(0).getAsJsonObject();sampler.addProperty("interpolation","STEP");assertEquals(-.5,compile(doc).frame(10).parts().getFirst().vertices().getFirst());
        sampler.addProperty("input",accessor(doc,"SCALAR",1,5126,0,10));assertThrows(IllegalArgumentException.class,()->compile(doc));
    }
    @Test void publishCommitReloadAndExactAuthorSource()throws Exception{
        var doc=document();var before=doc.deepCopy();var prepared=ExternalAssetCompiler.prepare(doc,"held");
        var published=new PublishedAssetStore(directory.resolve("reality/assets")).commit(prepared);
        var refs=ExternalContentCompiler.assetReferences(prepared,published);var product=ExternalContentCompiler.compile(doc,"held",refs);
        assertEquals(VisualAssetReference.ITEM_MODEL,product.item().resolve(null).visualAsset().category());
        assertEquals(before,doc);assertTrue(refs.values().iterator().next().resource().endsWith(".json"));
        var source=ItemAuthoringSourceStore.create(product.id(),doc,"held",product.item(),refs);
        assertEquals(source,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(source),ItemAuthoringSourceStore.Source.class));
        assertEquals(published,new PublishedAssetStore(directory.resolve("reality/assets")).commit(prepared));
        assertEquals(product.item(),com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(product.item()),ItemBlueprint.class));
    }
    @Test void paneIsBoundToExactObjectMeshAndSurvivesAuthorSourceRoundTrip()throws Exception{
        var doc=document();var board=ExternalAssetCompilerTest.boards(doc).get(0).getAsJsonObject();
        String rootId=DraftFields.text(ExternalAssetCompilerTest.root(doc),"id","");
        var pane=JsonParser.parseString("""
            {"id":"pane","type":"function","ability":"peek","enabled":true,"params":{},"peekOverrides":[],
             "peekSurface":{"mode":"model","modelAsset":"mesh","parts":["node:0/primitive:0"]}}
            """).getAsJsonObject();pane.addProperty("parentId",rootId);board.getAsJsonArray("nodes").add(pane);
        board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\""+rootId+"\",\"to\":\"pane\",\"port\":\"next\",\"mount\":true}"));
        var prepared=ExternalAssetCompiler.prepare(doc,"held");assertEquals(1,prepared.references().size());
        var refs=ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared));var product=ExternalContentCompiler.compile(doc,"held",refs);
        var selected=product.item().resolve(null);var surface=selected.capabilities().peek().surface();assertTrue(surface.matches(selected.visualAsset()));
        var source=ItemAuthoringSourceStore.create(product.id(),doc,"held",product.item(),refs);
        assertEquals(source,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(com.reality.common.creator.schema.CreatorJson.JSON.toJson(source),ItemAuthoringSourceStore.Source.class));
        pane.getAsJsonObject("peekSurface").getAsJsonArray("parts").set(0,new JsonPrimitive("node:7/primitive:0"));
        assertThrows(IllegalArgumentException.class,()->ExternalAssetCompiler.prepare(doc,"held"));
        pane.getAsJsonObject("peekSurface").addProperty("modelAsset","old-mesh");
        assertThrows(IllegalArgumentException.class,()->ExternalAssetCompiler.prepare(doc,"held"));
    }
    @Test void placedPaneRequiresARealCommonClippingPlane(){
        var mesh=compile(gltf());var plane=mesh.plane(Set.of("node:0/primitive:0"));assertEquals(1,plane.nz());
        assertThrows(IllegalArgumentException.class,()->mesh.plane(Set.of("missing")));
        var shifted=new ArrayList<>(mesh.parts().getFirst().vertices());for(int i=2;i<shifted.size();i+=12)shifted.set(i,shifted.get(i)+.1);
        var second=new PublishedMesh(mesh.materials(),List.of(mesh.parts().getFirst(),new PublishedMesh.Part("node:1/primitive:0",0,shifted)));
        assertThrows(IllegalArgumentException.class,()->second.plane(Set.of("node:0/primitive:0","node:1/primitive:0")));
    }
    @Test void overrideTextureAndRotationArePartOfThePublishedIdentity()throws Exception{
        var doc=document();var root=ExternalAssetCompilerTest.root(doc);var first=ExternalAssetCompiler.prepare(doc,"held");
        root.getAsJsonObject("props").addProperty("rotationZ",90);var rotated=ExternalAssetCompiler.prepare(doc,"held");assertNotEquals(first.references(),rotated.references());
        root.getAsJsonObject("props").addProperty("textureAsset","image");
        var textured=ExternalAssetCompiler.prepare(doc,"held");var refs=ExternalContentCompiler.assetReferences(textured,PublishedAssetStore.plan(textured));
        var product=ExternalContentCompiler.compile(doc,"held",refs);assertTrue(product.item().resolve(null).visualAsset().model());
        assertDoesNotThrow(()->ItemAuthoringSourceStore.create(product.id(),doc,"held",product.item(),refs));
    }
    @Test void rejectsExternalFilesCyclesHugeAccessorsAndNonFiniteVertices(){
        var remote=gltf();remote.getAsJsonArray("buffers").get(0).getAsJsonObject().addProperty("uri","https://example.org/private");assertThrows(IllegalArgumentException.class,()->compile(remote));
        var cycle=gltf();cycle.getAsJsonArray("nodes").get(0).getAsJsonObject().add("children",JsonParser.parseString("[0]"));assertThrows(IllegalArgumentException.class,()->compile(cycle));
        var big=gltf();big.getAsJsonArray("accessors").get(0).getAsJsonObject().addProperty("count",Integer.MAX_VALUE);assertThrows(IllegalArgumentException.class,()->compile(big));
        var bad=gltf();byte[] bytes=new byte[36];ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putFloat(Float.NaN);bad.getAsJsonArray("buffers").get(0).getAsJsonObject().addProperty("uri","data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(bytes));assertThrows(IllegalArgumentException.class,()->compile(bad));
    }
    @Test void unsupportedAnimationNeverSilentlyBecomesStatic(){var animated=gltf();animated.add("animations",JsonParser.parseString("[{}]"));assertTrue(assertThrows(IllegalArgumentException.class,()->compile(animated)).getMessage().contains("动画"));}
    @Test void blockAndEntityKeepTheirOwnVisualCategoriesAndSources()throws Exception{
        var doc=ExternalPlacementCompilerTest.document();
        var library=new JsonArray();library.add(asset(gltf()));doc.getAsJsonObject("privateContent").getAsJsonObject("studio").add("assets",library);
        var board=ExternalAssetCompilerTest.boards(doc).get(0).getAsJsonObject();
        for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(DraftFields.text(n,"id","").equals("block"))n.getAsJsonObject("props").addProperty("modelAsset","mesh");}
        var prepared=ExternalAssetCompiler.prepare(doc,"place-test");var refs=ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared));
        var product=ExternalContentCompiler.compile(doc,"place-test",refs);
        var placed=product.item().placements().values().iterator().next();assertEquals(VisualAssetReference.BLOCK_MODEL,placed.canvas().resolve("","",new ExternalPlacementCompilerTest.Context(0)).visualAsset().category());
        assertDoesNotThrow(()->ItemAuthoringSourceStore.create(product.id(),doc,"place-test",product.item(),refs));
        assertThrows(IllegalArgumentException.class,()->new ItemBlueprintStore.Catalog(41,List.of(product.item())));

        var entityDoc=ExternalEntityCompilerTest.document();entityDoc.getAsJsonObject("privateContent").getAsJsonObject("studio").add("assets",library.deepCopy());
        var root=ExternalEntityCompilerTest.board(entityDoc).getAsJsonArray("nodes").get(0).getAsJsonObject();root.getAsJsonObject("props").addProperty("modelAsset","mesh");
        var ep=ExternalAssetCompiler.prepare(entityDoc,"entity-content");var er=ExternalContentCompiler.assetReferences(ep,PublishedAssetStore.plan(ep));
        var entity=ExternalContentCompiler.compile(entityDoc,"entity-content",er).entity();
        assertEquals(VisualAssetReference.ENTITY_MODEL,entity.canvas().resolve("","",ExternalEntityCompilerTest.context(50,true)).visualAsset().category());
        assertDoesNotThrow(()->EntityAuthoringSourceStore.create(entity.id(),entityDoc,"entity-content",entity,er));
        assertThrows(IllegalArgumentException.class,()->new EntityBlueprintStore.Catalog(18,List.of(entity)));
    }
    @Test void normalizationAndReflectedTransformsDoNotChangeWorldDimensions(){
        var source=gltf();source.getAsJsonArray("nodes").get(0).getAsJsonObject().add("scale",JsonParser.parseString("[-2,3,1]"));
        var mesh=compile(source);var vertices=mesh.parts().getFirst().vertices();assertEquals(-.5,vertices.get(1));
        assertEquals(1,vertices.get(5)); // Reflection fixes winding without turning the front normal inward.
    }
    @Test void glbTrailingBytesAndAccessorStrideAreRejected(){
        var source=gltf();source.getAsJsonArray("bufferViews").get(0).getAsJsonObject().addProperty("byteStride",4);assertThrows(IllegalArgumentException.class,()->compile(source));
        var invalid=gltf();invalid.getAsJsonArray("accessors").get(0).getAsJsonObject().addProperty("byteOffset",4);assertThrows(IllegalArgumentException.class,()->compile(invalid));
    }
    @Test void glbUsesSameMeshContract(){
        var gltf=gltf();String uri=gltf.getAsJsonArray("buffers").get(0).getAsJsonObject().remove("uri").getAsString();byte[] binary=Base64.getDecoder().decode(uri.substring(uri.indexOf(',')+1));
        byte[] json=gltf.toString().getBytes(StandardCharsets.UTF_8);int padded=(json.length+3)/4*4;var data=ByteBuffer.allocate(12+8+padded+8+binary.length).order(ByteOrder.LITTLE_ENDIAN);
        data.putInt(0x46546c67).putInt(2).putInt(data.capacity()).putInt(padded).putInt(0x4e4f534a).put(json);while(data.position()<20+padded)data.put((byte)32);data.putInt(binary.length).putInt(0x004e4942).put(binary);
        var asset=asset(gltf);asset.addProperty("data","data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(data.array()));
        assertEquals(compile(gltf()),GltfModelCompiler.compile(asset,new JsonObject(),"item",null));
    }
}

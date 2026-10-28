package com.reality.common.creator.content;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.authoring.ExternalAssetCompiler;
import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.common.creator.authoring.ExternalPlacementCompilerTest;

import com.google.gson.*;
import com.reality.core.creator.content.BlockBlueprint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.List;
import static com.reality.common.creator.authoring.ExternalAssetCompilerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class BlockAuthoringSourceStoreTest {
    @TempDir Path data;
    @Test void nonPeekUpgradePreservesPreviouslyPublishedAuthorFingerprint()throws Exception{
        // Minimal form of the existing pre-peek CanvasQA author source. The expected digest is
        // pinned to the accepted old configuration, not computed from the new compiler.
        var document=JsonParser.parseString("""
            {"privateContent":{"studio":{"variables":[{"id":"instancebrowser:own","name":"实例保留值","domain":"block","initial":7}],"canvas":{"boards":[
            {"id":"f9693e35-c000-4bc3-8ea8-f876555f8f36","name":"实例浏览器联调 · 本体","kind":"block","form":"base","values":{},"nodes":[
            {"id":"b89fc643-6a31-47d8-b48e-00dd3c48cc90","type":"object","name":"实例浏览器联调","kind":"block","props":{"appearance":"minecraft:diamond_block"},"values":{"instancebrowser:own":7}}],"edges":[]}]}}}}
            """).getAsJsonObject();
        String board="f9693e35-c000-4bc3-8ea8-f876555f8f36",hash="218a8d2c297ce1f0fc5601c06ab3e1e317b43776212b0ea54761e3804e0a709b";
        var product=ExternalContentCompiler.compile(document,board);var definition=product.item().placements().values().iterator().next();
        assertNull(definition.canvas().nodes().getFirst().extra());assertEquals(hash,BlockAuthoringSourceStore.fingerprint(definition));
        var row=new BlockAuthoringSourceStore.Source(1,product.id(),definition.id(),hash,board,document);
        assertFalse(com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(row).getAsJsonObject().has("textures"),"legacy source JSON remains unchanged when no assets are used");
        var file=data.resolve("block-author-sources").resolve(product.id()+"-"+hash+".json");Files.createDirectories(file.getParent());Files.writeString(file,com.reality.common.creator.schema.CreatorJson.JSON.toJson(row));var before=Files.readString(file);
        assertEquals(row,new BlockAuthoringSourceStore(data).find(product.id(),hash).orElseThrow());assertEquals(before,Files.readString(file));
    }
    private BlockBlueprint flow(JsonObject document){return ExternalContentCompiler.compile(document,"place-test").item().placements().values().iterator().next();}
    @Test void extractsOnlyAcceptedPlacedSubgraphAndRoundTripsPrivateStore()throws Exception{
        var document=ExternalPlacementCompilerTest.document();var before=document.deepCopy();var accepted=flow(document);
        var source=BlockAuthoringSourceStore.extract(document,"place-test",accepted);
        assertEquals(before,document);assertEquals(accepted,flow(source));
        var nodes=ExternalPlacementCompilerTest.board(source).getAsJsonArray("nodes");
        assertEquals(5,nodes.size());assertFalse(nodes.toString().contains("\"ability\":\"place\""));
        var product=ExternalContentCompiler.compile(document,"place-test");var row=new BlockAuthoringSourceStore.Source(BlockAuthoringSourceStore.FORMAT,product.id(),accepted.id(),BlockAuthoringSourceStore.fingerprint(accepted),"place-test",source);
        var store=new BlockAuthoringSourceStore(data);store.save(row);
        assertEquals(row,new BlockAuthoringSourceStore(data).find(product.id(),row.hash()).orElseThrow());
        var copied=row.document();copied.addProperty("arbitrary",true);assertFalse(row.document().has("arbitrary"));
    }
    @Test void preservesRawVariableIdsAndStandaloneBoardInitialValues(){
        var doc=JsonParser.parseString(ExternalPlacementCompilerTest.document().toString().replace("place:energy","block.energy")).getAsJsonObject();
        var accepted=flow(doc);var extracted=BlockAuthoringSourceStore.extract(doc,"place-test",accepted);
        assertEquals(accepted,flow(extracted));assertTrue(ExternalPlacementCompilerTest.board(extracted).getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("values").has("block.energy"));
        var b=ExternalPlacementCompilerTest.board(doc);b.getAsJsonArray("nodes").remove(0);b.getAsJsonArray("nodes").remove(0);b.getAsJsonArray("edges").remove(0);b.getAsJsonArray("edges").remove(0);
        b.add("values",b.getAsJsonArray("nodes").get(0).getAsJsonObject().remove("values"));accepted=flow(doc);
        assertEquals(accepted,flow(BlockAuthoringSourceStore.extract(doc,"place-test",accepted)));
    }
    @Test void newerDraftCannotImpersonateAcceptedFlowOrClaimItsHash(){
        var document=ExternalPlacementCompilerTest.document();var accepted=flow(document);var product=ExternalContentCompiler.compile(document,"place-test");
        ExternalPlacementCompilerTest.board(document).getAsJsonArray("nodes").get(2).getAsJsonObject().getAsJsonObject("props").addProperty("appearance","minecraft:glass");
        assertThrows(IllegalArgumentException.class,()->BlockAuthoringSourceStore.extract(document,"place-test",accepted));
        var source=BlockAuthoringSourceStore.extract(document,"place-test",flow(document));
        assertThrows(IllegalArgumentException.class,()->new BlockAuthoringSourceStore.Source(1,product.id(),accepted.id(),BlockAuthoringSourceStore.fingerprint(accepted),"place-test",source));
    }
    @Test void placedSourceRetainsExactPublishedAddressesWithoutCopyingHeldTexture()throws Exception{
        var document=ExternalPlacementCompilerTest.document();var board=ExternalPlacementCompilerTest.board(document);
        var library=new JsonArray();library.add(asset("held-image","texture","image/png",image("PNG")));library.add(asset("block-image","texture","image/jpeg",image("JPEG")));
        document.getAsJsonObject("privateContent").getAsJsonObject("studio").add("assets",library);
        board.getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonObject("props").addProperty("textureAsset","held-image");
        board.getAsJsonArray("nodes").get(2).getAsJsonObject().getAsJsonObject("props").addProperty("textureAsset","block-image");
        var before=document.deepCopy();var prepared=ExternalAssetCompiler.prepare(document,"place-test");assertEquals(2,prepared.assetsByHash().size());
        var refs=ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared));
        var product=ExternalContentCompiler.compile(document,"place-test",refs);var accepted=product.item().placements().values().iterator().next();
        var row=BlockAuthoringSourceStore.create(product.id(),document,"place-test",accepted,refs);
        assertEquals(before,document);assertEquals(BlockAuthoringSourceStore.FORMAT,row.format());assertEquals(1,row.textures().size());
        assertEquals(accepted.canvas().nodes().getFirst().visualAsset(),row.textures().getFirst().asset());
        assertEquals(1,assets(row.document()).size());assertEquals("block-image",assets(row.document()).get(0).getAsJsonObject().get("id").getAsString());
        assertFalse(row.document().toString().contains("held-image"));
        var store=new BlockAuthoringSourceStore(data);store.save(row);
        var restored=new BlockAuthoringSourceStore(data).find(product.id(),row.hash()).orElseThrow();assertEquals(row,restored);
        // A new plan for the extracted subset has a different bundle. Reload must keep the
        // original accepted address, not silently change that identity or its source hash.
        var subset=ExternalAssetCompiler.prepare(row.document(),"place-test");
        assertNotEquals(row.textures().getFirst().asset().resource(),ExternalContentCompiler.assetReferences(subset,PublishedAssetStore.plan(subset)).values().iterator().next().resource());
        assertEquals(BlockAuthoringSourceStore.fingerprint(accepted),restored.hash());
        assertThrows(IllegalArgumentException.class,()->new BlockAuthoringSourceStore.Source(1,row.item(),row.flow(),row.hash(),row.board(),row.document(),row.textures()));
        assertThrows(IllegalArgumentException.class,()->new BlockAuthoringSourceStore.Source(2,row.item(),row.flow(),row.hash(),row.board(),row.document(),null));
        var corrupt=row.document();assets(corrupt).get(0).getAsJsonObject().add("data",library.get(0).getAsJsonObject().get("data"));
        assertThrows(IllegalArgumentException.class,()->new BlockAuthoringSourceStore.Source(2,row.item(),row.flow(),row.hash(),row.board(),corrupt,row.textures()));
        assertThrows(IllegalArgumentException.class,()->new BlockAuthoringSourceStore.Source(2,row.item(),row.flow(),row.hash(),row.board(),row.document(),List.of(row.textures().getFirst(),row.textures().getFirst())));
    }
}

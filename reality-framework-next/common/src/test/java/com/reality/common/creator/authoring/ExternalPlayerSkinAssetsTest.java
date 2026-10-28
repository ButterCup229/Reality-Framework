package com.reality.common.creator.authoring;
import com.reality.common.creator.rule.ExternalPlayerRuleCompilerTest;

import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.common.creator.player.PlayerDisplayEventStore;
import com.reality.common.creator.rule.ExternalRuleStore;
import com.reality.common.creator.schema.PlayerSkinAssetSchema;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalPlayerViewCompilerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ExternalPlayerSkinAssetsTest {
    @TempDir Path root;
    private static void skins(JsonObject document)throws Exception{
        var image=new BufferedImage(64,64,BufferedImage.TYPE_INT_ARGB);image.setRGB(8,8,0xff55aaff);
        var bytes=new ByteArrayOutputStream();ImageIO.write(image,"PNG",bytes);
        var assets=new JsonArray();assets.add(ExternalAssetCompilerTest.asset("custom-skin","texture","image/png",bytes.toByteArray()));
        image.setRGB(8,8,0xffeeaa55);bytes.reset();ImageIO.write(image,"PNG",bytes);assets.add(ExternalAssetCompilerTest.asset("event-skin","texture","image/png",bytes.toByteArray()));
        document.getAsJsonObject("privateContent").getAsJsonObject("studio").add("assets",assets);
    }
    @Test void rootAndEventUseTheSameBundleAndSurviveStoreAndEventReload()throws Exception{
        var document=ExternalPlayerRuleCompilerTest.mixed();skins(document);
        var props=node(document,"root").getAsJsonObject("props");props.addProperty("skinSource","custom");props.addProperty("textureAsset","custom-skin");props.addProperty("skinModel","slim");
        var effect=node(document,"skin");effect.addProperty("skinSource","custom");effect.addProperty("textureAsset","event-skin");
        var before=document.deepCopy();var result=ExternalPlayerRuleCompiler.compile(document,"sight");assertEquals(before,document);
        var published=new PublishedAssetStore(root.resolve("assets")).commit(result.assets());
        var references=PlayerSkinAssetSchema.references(List.of(result.view()),List.of(result.rule()));assertEquals(2,references.size());
        for(var ref:references){assertEquals(VisualAssetReference.PLAYER_SKIN,ref.category());assertTrue(ref.resource().contains(published.bundleHash()));assertEquals(64,ref.width());}
        var store=new ExternalRuleStore(root);store.save(result.rule(),result.view());var reload=new ExternalRuleStore(root).catalog();
        assertEquals(references,PlayerSkinAssetSchema.references(reload.views(),reload.rules()));assertThrows(IllegalArgumentException.class,()->new ExternalRuleStore.Catalog(27,1,reload.rules(),reload.views()));
        var output=ExternalPlayerRuleCompilerTest.effects(result.rule()).stream().map(CanvasEventProgram.Effect::displayAction).filter(Objects::nonNull).findFirst().orElseThrow();
        var target=UUID.randomUUID();var displayStore=new PlayerDisplayEventStore(root);var entry=new PlayerDisplayEventStore.Entry(target,result.rule().id(),0,"skin",UUID.randomUUID(),200,0,output.display());
        displayStore.replace(target,List.of(),List.of(entry));assertEquals(List.of(entry),new PlayerDisplayEventStore(root).player(target));
        assertThrows(IllegalArgumentException.class,()->new PlayerDisplayEventStore.Data(1,List.of(entry)));
    }
    @Test void invalidDimensionsOrMixedOnlineModeAreNotSilentlyDiscarded()throws Exception{
        var document=document();skins(document);var props=node(document,"root").getAsJsonObject("props");props.addProperty("textureAsset","custom-skin");
        assertNotNull(ExternalPlayerRuleCompiler.compile(document,"sight").view().nodes().getFirst().display().skin().asset());
        props.addProperty("skinSource","online_random");assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(document,"sight"));
        props.addProperty("skinSource","custom");var assets=document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("assets");
        assets.set(0,ExternalAssetCompilerTest.asset("custom-skin","texture","image/png",ExternalAssetCompilerTest.image("PNG")));assertThrows(IllegalArgumentException.class,()->ExternalPlayerRuleCompiler.compile(document,"sight"));
    }
    @Test void oldRandomSkinSerializationKeepsItsExistingShape(){var old=new CanvasPlayerView.Skin(true,true,"keep");var json=com.reality.common.creator.schema.CreatorJson.JSON.toJson(old);assertFalse(json.contains("asset"));assertFalse(json.contains("model"));assertEquals(old,com.reality.common.creator.schema.CreatorJson.JSON.fromJson(json,CanvasPlayerView.Skin.class));}
}

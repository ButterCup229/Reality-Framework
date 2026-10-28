package com.reality.neoforge.client.resource;

import com.google.gson.JsonParser;
import com.reality.core.creator.appearance.VisualAssetReference;
import net.minecraft.SharedConstants;
import net.minecraft.server.packs.PackType;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PublishedItemAssetPackTest {
    private static VisualAssetReference ref(String category){return new VisualAssetReference(category,"reality:external/"+"a".repeat(64)+"/"+"b".repeat(64)+".png","b".repeat(64),16,16);}
    @Test void sameImageUsedByItemAndBlockKeepsBothModelsWithOneImmutableTexture()throws Exception{
        SharedConstants.tryDetectVersion();var item=ref(VisualAssetReference.ITEM_TEXTURE);var block=ref(VisualAssetReference.BLOCK_TEXTURE);
        var image=new java.awt.image.BufferedImage(16,16,java.awt.image.BufferedImage.TYPE_INT_ARGB);var out=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"PNG",out);byte[] bytes=out.toByteArray(),original=bytes.clone();var pack=new PublishedItemAssetPack(Map.of(item,bytes,block,bytes));bytes[0]=99;
        var resources=new HashMap<String,byte[]>();
        pack.listResources(PackType.CLIENT_RESOURCES,PublishedItemAssetPack.NAMESPACE,"",(id,reader)->{try(var in=reader.get()){resources.put(id.getPath(),in.readAllBytes());}catch(Exception error){throw new AssertionError(error);}});
        assertEquals(3,resources.size());assertArrayEquals(original,resources.get("textures/item/"+item.hash()+".png"));
        for(var entry:Map.of(item,"minecraft:item/generated",block,"minecraft:block/cube_all").entrySet()){
            var path="models/"+PublishedItemAssetPack.model(entry.getKey()).id().getPath()+".json";
            var model=JsonParser.parseString(new String(resources.get(path),StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(entry.getValue(),model.get("parent").getAsString());
            assertTrue(model.getAsJsonObject("textures").toString().contains("reality_external:item/"+item.hash()));
        }
        assertNull(pack.getResource(PackType.CLIENT_RESOURCES,net.minecraft.resources.ResourceLocation.parse("minecraft:textures/block/stone.png")));
        assertEquals(Set.of(PublishedItemAssetPack.NAMESPACE),pack.getNamespaces(PackType.CLIENT_RESOURCES));
    }
    @Test void modelMaterialsStayNamespacedAndAnimationMetadataIsExplicit()throws Exception{
        SharedConstants.tryDetectVersion();var image=new java.awt.image.BufferedImage(1,2,java.awt.image.BufferedImage.TYPE_INT_ARGB);var out=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"PNG",out);
        var animation=new com.reality.core.creator.appearance.TextureAnimation(1,1,List.of(1,2));byte[] png=com.reality.common.creator.assets.TextureAnimationPng.attach(out.toByteArray(),animation);
        String hash=com.reality.common.creator.assets.AssetPayloads.sha256(png);var ref=new VisualAssetReference(VisualAssetReference.ITEM_TEXTURE,"reality:external/"+"a".repeat(64)+"/"+hash+".png",hash,1,2,animation);
        var pack=new PublishedItemAssetPack(Map.of(ref,png));var metadata=pack.getResource(PackType.CLIENT_RESOURCES,PublishedItemAssetPack.id("textures/item/"+hash+".png.mcmeta"));assertNotNull(metadata);
        try(var input=metadata.get()){var json=JsonParser.parseString(new String(input.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();assertEquals(2,json.getAsJsonObject("animation").getAsJsonArray("frames").size());}
        var vertices=new ArrayList<Double>();for(var xyz:List.of(new double[]{0,0,0},new double[]{1,0,0},new double[]{0,1,0}))for(double n:new double[]{xyz[0],xyz[1],xyz[2],0,0,1,0,0,1,1,1,1})vertices.add(n);
        var mesh=new com.reality.common.creator.assets.PublishedMesh(List.of(new com.reality.common.creator.assets.PublishedMesh.Material(Base64.getEncoder().encodeToString(out.toByteArray()),1,2,"OPAQUE",false)),List.of(new com.reality.common.creator.assets.PublishedMesh.Part("node:0/primitive:0",0,vertices)));
        var bytes=mesh.encode();String mh=com.reality.common.creator.assets.AssetPayloads.sha256(bytes);var model=new VisualAssetReference(VisualAssetReference.ITEM_MODEL,"reality:external/"+"a".repeat(64)+"/"+mh+".json",mh,4096,1);var mp=new PublishedItemAssetPack(Map.of(model,bytes));
        assertEquals(mesh,mp.mesh(model));assertNotNull(mp.getResource(PackType.CLIENT_RESOURCES,PublishedItemAssetPack.id("textures/mesh/"+mh+"/0.png")));assertNull(mp.getResource(PackType.CLIENT_RESOURCES,net.minecraft.resources.ResourceLocation.parse("minecraft:models/item/apple.json")));
        var atlas=mp.getResource(PackType.CLIENT_RESOURCES,net.minecraft.resources.ResourceLocation.withDefaultNamespace("atlases/blocks.json"));assertNotNull(atlas);
        try(var input=atlas.get()){
            var sources=JsonParser.parseString(new String(input.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("sources");
            assertEquals(1,sources.size());assertEquals("minecraft:single",sources.get(0).getAsJsonObject().get("type").getAsString());
            assertEquals("reality_external:mesh/"+mh+"/0",sources.get(0).getAsJsonObject().get("resource").getAsString());
        }
        assertEquals(Set.of("minecraft",PublishedItemAssetPack.NAMESPACE),mp.getNamespaces(PackType.CLIENT_RESOURCES));
        var vanilla=new ArrayList<String>();mp.listResources(PackType.CLIENT_RESOURCES,"minecraft","",(id,reader)->vanilla.add(id.toString()));
        assertEquals(List.of("minecraft:atlases/blocks.json"),vanilla,"do not leak external models into the vanilla namespace");
    }
}

package com.reality.neoforge.client.resource;

import com.reality.core.creator.appearance.VisualAssetReference;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.repository.*;
import net.minecraft.server.packs.resources.IoSupplier;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Frozen, namespaced textures and sprite-registration models; never overrides vanilla assets. */
final class PublishedItemAssetPack extends AbstractPackResources {
    static final String NAMESPACE="reality_external";
    static final PackLocationInfo LOCATION=new PackLocationInfo("reality/external-items",
            Component.literal("Reality · 世界物品与方块素材"),PackSource.SERVER,Optional.empty());
    private final Map<ResourceLocation,byte[]> files;
    private final byte[] metadata;
    private final Set<String> namespaces;
    private final Map<String,com.reality.common.creator.assets.PublishedMesh> meshes;

    PublishedItemAssetPack(Map<VisualAssetReference,byte[]> textures) {
        super(LOCATION);
        var next=new LinkedHashMap<ResourceLocation,byte[]>();
        var geometry=new LinkedHashMap<String,com.reality.common.creator.assets.PublishedMesh>();
        var atlasSources=new com.google.gson.JsonArray();var sprites=new HashSet<String>();
        for(var entry:textures.entrySet()){
            var ref=entry.getKey();String texture="item/"+ref.hash();
            if(ref.model()){
                var mesh=geometry.computeIfAbsent(ref.hash(),k->com.reality.common.creator.assets.PublishedMesh.decode(entry.getValue()));
                for(int i=0;i<mesh.materials().size();i++){
                    String path="mesh/"+ref.hash()+"/"+i;
                    next.put(id("textures/"+path+".png"),mesh.materials().get(i).bytes());
                    next.put(id("models/"+path+".json"),cube(path));
                    if(sprites.add(path)){
                        var source=new com.google.gson.JsonObject();source.addProperty("type","minecraft:single");source.addProperty("resource",NAMESPACE+":"+path);atlasSources.add(source);
                    }
                }
                next.put(id("models/"+model(ref).id().getPath()+".json"),cube("mesh/"+ref.hash()+"/0"));
                continue;
            }
            // One PNG can legitimately be used by an item and a placed block. Deduplicate
            // bytes, not models: both model categories must still be registered.
            next.computeIfAbsent(id("textures/"+texture+".png"),ignored->entry.getValue().clone());
            var animation=com.reality.common.creator.assets.TextureAnimationPng.read(entry.getValue(),ref.width(),ref.height());
            if(!Objects.equals(animation,ref.animation()))throw new IllegalArgumentException("动画贴图与发布引用不一致");
            if(animation!=null)next.put(id("textures/"+texture+".png.mcmeta"),com.reality.common.creator.assets.TextureAnimationPng.metadata(animation));
            boolean block=VisualAssetReference.BLOCK_TEXTURE.equals(ref.category());
            next.put(id("models/"+model(ref).id().getPath()+".json"),("{\"parent\":\"minecraft:"+(block?"block/cube_all":"item/generated")+"\",\"textures\":{\""+(block?"all":"layer0")+"\":\""+NAMESPACE+":"+texture+"\"}}")
                    .getBytes(StandardCharsets.UTF_8));
        }
        // Since 1.19, a model reference alone no longer registers an atlas sprite.
        // Vanilla's default atlas scans block/ and item/, not our mesh/ directory.
        // Atlas JSON stacks merge; this adds exact immutable sprites without replacing vanilla sources.
        if(!atlasSources.isEmpty()){
            var atlas=new com.google.gson.JsonObject();atlas.add("sources",atlasSources);
            next.put(ResourceLocation.withDefaultNamespace("atlases/blocks.json"),atlas.toString().getBytes(StandardCharsets.UTF_8));
        }
        files=Map.copyOf(next);
        namespaces=files.keySet().stream().map(ResourceLocation::getNamespace).collect(java.util.stream.Collectors.toUnmodifiableSet());
        meshes=Map.copyOf(geometry);
        metadata=("{\"pack\":{\"pack_format\":"+SharedConstants.getCurrentVersion().getPackVersion(PackType.CLIENT_RESOURCES)
                +",\"description\":\"Reality world item and block textures\"}}").getBytes(StandardCharsets.UTF_8);
    }
    private static byte[] cube(String texture){return ("{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\""+NAMESPACE+":"+texture+"\"}}").getBytes(StandardCharsets.UTF_8);}
    com.reality.common.creator.assets.PublishedMesh mesh(VisualAssetReference ref){return meshes.get(ref.hash());}
    static net.minecraft.client.resources.model.ModelResourceLocation material(VisualAssetReference ref,int index){return net.minecraft.client.resources.model.ModelResourceLocation.standalone(id("mesh/"+ref.hash()+"/"+index));}
    static ResourceLocation id(String path){return ResourceLocation.fromNamespaceAndPath(NAMESPACE,path);}
    static net.minecraft.client.resources.model.ModelResourceLocation model(VisualAssetReference ref){
        return net.minecraft.client.resources.model.ModelResourceLocation.standalone(id(
                (ref.model()?"mesh-model/":VisualAssetReference.BLOCK_TEXTURE.equals(ref.category())?"block/":"item/")+ref.hash()));
    }
    @Override public IoSupplier<InputStream> getRootResource(String... path){return path.length==1&&path[0].equals("pack.mcmeta")?()->new ByteArrayInputStream(metadata):null;}
    @Override public IoSupplier<InputStream> getResource(PackType type,ResourceLocation id){var data=type==PackType.CLIENT_RESOURCES?files.get(id):null;return data==null?null:()->new ByteArrayInputStream(data);}
    @Override public void listResources(PackType type,String namespace,String path,ResourceOutput output){
        if(type!=PackType.CLIENT_RESOURCES||!namespaces.contains(namespace))return;
        files.forEach((id,bytes)->{if(id.getNamespace().equals(namespace)&&(path.isEmpty()||id.getPath().startsWith(path+"/")))output.accept(id,()->new ByteArrayInputStream(bytes));});
    }
    @Override public Set<String> getNamespaces(PackType type){return type==PackType.CLIENT_RESOURCES?namespaces:Set.of();}
    @Override public void close(){}
}

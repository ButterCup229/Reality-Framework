package com.reality.neoforge.client.editor;
import com.reality.common.creator.assets.AssetPayloads;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.common.creator.assets.PublishedMesh;
import com.reality.common.creator.authoring.ExternalAssetCompiler;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import com.reality.neoforge.client.resource.PublishedMeshBakedModel;
import com.reality.neoforge.client.render.entity.ClientEntityTextureOverride;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceMetadata;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.Direction;
import java.util.*;
import java.util.concurrent.*;

/** Draft assets share the publication compiler, but use private textures, never the world atlas.
 * Compilation is off-thread and cached by content, not by camera angle. */
final class EditorPreviewAssets implements AutoCloseable {
    private record Prepared(String key,String kind,AssetBundle assets){}
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"Reality preview preparation");t.setDaemon(true);return t;});
    private static final Map<String,CompletableFuture<Prepared>> preparing=new LinkedHashMap<>();
    private static final Map<String,EditorPreviewAssets> ready=new LinkedHashMap<>(4,.75f,true);
    private static final EditorPreviewAssets EMPTY=new EditorPreviewAssets();
    private final String key,kind;
    private final List<Sprite> textures=new ArrayList<>();
    private final Map<String,Sprite> properties=new HashMap<>();
    private PublishedMeshBakedModel mesh;
    private List<BakedQuad> itemQuads;
    private long pixels;
    private EditorPreviewAssets(){key="";kind="";}
    private static final class Sprite extends TextureAtlasSprite implements AutoCloseable {
        final ResourceLocation id;final NativeImage sheet;final com.reality.core.creator.appearance.TextureAnimation animation;final DynamicTexture texture;int frame;
        Sprite(ResourceLocation id,SpriteContents contents,NativeImage sheet,com.reality.core.creator.appearance.TextureAnimation animation){super(id,contents,contents.width(),contents.height(),0,0);this.id=id;this.sheet=sheet;this.animation=animation;var copy=new NativeImage(contents.width(),contents.height(),false);copy.copyFrom(contents.getOriginalImage());texture=new DynamicTexture(copy);Minecraft.getInstance().getTextureManager().register(id,texture);}
        void update(){if(animation==null)return;var mc=Minecraft.getInstance();int next=animation.frame(mc.level.getGameTime());if(next==frame)return;int columns=sheet.getWidth()/animation.frameWidth();sheet.copyRect(texture.getPixels(),next%columns*animation.frameWidth(),next/columns*animation.frameHeight(),0,0,animation.frameWidth(),animation.frameHeight(),false,false);texture.upload();frame=next;}
        @Override public void close(){Minecraft.getInstance().getTextureManager().release(id);contents().close();if(sheet!=null)sheet.close();}
    }
    private Sprite texture(byte[] bytes,com.reality.core.creator.appearance.TextureAnimation animation)throws Exception{
        var image=NativeImage.read(new java.io.ByteArrayInputStream(bytes));NativeImage sheet=null;
        if(animation!=null){sheet=image;image=new NativeImage(animation.frameWidth(),animation.frameHeight(),false);sheet.copyRect(image,0,0,0,0,image.getWidth(),image.getHeight(),false,false);}
        var id=ResourceLocation.fromNamespaceAndPath("reality","editor_preview/"+key+"/"+textures.size());
        var contents=new SpriteContents(id,new FrameSize(image.getWidth(),image.getHeight()),image,ResourceMetadata.EMPTY);
        try{var sprite=new Sprite(id,contents,sheet,animation);textures.add(sprite);pixels+=(long)image.getWidth()*image.getHeight();if(sheet!=null)pixels+=(long)sheet.getWidth()*sheet.getHeight();return sprite;}catch(Exception e){contents.close();if(sheet!=null)sheet.close();throw e;}
    }
    private EditorPreviewAssets(Prepared data)throws Exception{
        key=data.key;kind=data.kind;
        try{
            for(var ref:data.assets.references().entrySet()){
                var a=data.assets.assetsByHash().get(ref.getValue());if(a.format()==AssetPayloads.Format.MODEL){
                    var geometry=PublishedMesh.decode(a.bytes());var sprites=new ArrayList<Sprite>();for(var material:geometry.materials())sprites.add(texture(material.bytes(),null));
                    mesh=new PublishedMeshBakedModel(Minecraft.getInstance().getModelManager().getMissingModel(),geometry,sprites::get);
                }else properties.put(ref.getKey().property(),texture(a.bytes(),a.animation()));
            }
            if(kind.equals("item")&&mesh==null&&properties.containsKey("textureAsset")){
                var sprite=properties.get("textureAsset");var block=BlockModel.fromString("{\"textures\":{\"layer0\":\"reality:preview\"}}");var generated=new ItemModelGenerator().generateBlockModel(m->sprite,block);var quads=new ArrayList<BakedQuad>();
                for(var element:generated.getElements())for(var face:element.faces.entrySet())quads.add(BlockModel.bakeFace(element,face.getValue(),sprite,face.getKey(),BlockModelRotation.X0_Y0));itemQuads=List.copyOf(quads);
            }
        }catch(Exception|Error e){close();throw e;}
    }
    static EditorPreviewAssets get(String kind,JsonObject raw,JsonArray assets)throws Exception{
        var props=new JsonObject();for(String k:List.of("modelAsset","textureAsset","rotationX","rotationY","rotationZ","modelAnimation","animationRate","visualScale"))if(raw.has(k))props.add(k,raw.get(k).deepCopy());
        for(String k:raw.keySet())if(k.startsWith("layerTexture_"))props.add(k,raw.get(k).deepCopy());
        if(EditorObjectPreview.text(props,"modelAsset","").isEmpty()&&EditorObjectPreview.text(props,"textureAsset","").isEmpty()&&props.keySet().stream().noneMatch(k->k.startsWith("layerTexture_")))return EMPTY;
        String key=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest((kind+props+assets).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var existing=ready.get(key);if(existing!=null)return existing;
        var future=preparing.get(key);if(future==null){
            // Completed requests for previews that have since been closed must not occupy every slot.
            if(preparing.size()>=4)preparing.entrySet().removeIf(e->e.getValue().isDone());
            if(preparing.size()>=4)return null;var frozen=assets.deepCopy();future=CompletableFuture.supplyAsync(()->new Prepared(key,kind,compile(kind,props,frozen)),WORKER);preparing.put(key,future);
        }
        if(!future.isDone())return null;preparing.remove(key);var result=new EditorPreviewAssets(future.join());ready.put(key,result);
        while(ready.size()>4||ready.size()>1&&ready.values().stream().mapToLong(a->a.pixels).sum()>16_777_216L)ready.remove(ready.keySet().iterator().next()).close();return result;
    }
    private static AssetBundle compile(String kind,JsonObject props,JsonArray assets){
        var node=new JsonObject();node.addProperty("id","preview");node.addProperty("type","object");node.addProperty("kind",kind);node.add("props",props);var nodes=new JsonArray();nodes.add(node);
        var board=new JsonObject();board.addProperty("id","preview");board.add("nodes",nodes);board.add("edges",new JsonArray());var boards=new JsonArray();boards.add(board);var canvas=new JsonObject();canvas.add("boards",boards);var studio=new JsonObject();studio.add("canvas",canvas);studio.add("assets",assets);var content=new JsonObject();content.add("studio",studio);var document=new JsonObject();document.add("privateContent",content);return ExternalAssetCompiler.prepare(document,"preview");
    }
    String key(){return key;}
    boolean hasModel(){return mesh!=null;}
    PlayerSkin skin(String model){var texture=properties.get("textureAsset");if(texture==null)throw new IllegalArgumentException("请选择玩家皮肤素材");return new PlayerSkin(texture.id,null,null,null,model.equals("slim")?PlayerSkin.Model.SLIM:PlayerSkin.Model.WIDE,false);}
    ClientEntityTextureOverride.Scope entityScope(Entity entity){var texture=properties.get("textureAsset");var layers=new HashMap<String,ResourceLocation>();properties.forEach((k,v)->{if(k.startsWith("layerTexture_"))layers.put(k.substring(13),v.id);});return ClientEntityTextureOverride.preview(entity,texture==null?null:texture.id,layers);}
    boolean draw(GuiGraphics gui,BlockState state,ItemStack stack,ItemDisplayContext display){
        if(mesh==null&&itemQuads==null&&!(state!=null&&properties.containsKey("textureAsset")))return false;
        for(var sprite:textures)sprite.update();var pose=gui.pose();
        // Published meshes inherit cube_all transforms; generated texture items inherit item/generated.
        if(kind.equals("item"))Minecraft.getInstance().getItemRenderer().getModel(new ItemStack(mesh==null?Items.PAPER:Items.STONE),null,null,0).applyTransform(display,pose,false);
        pose.translate(-.5,-.5,-.5);
        var quads=new ArrayList<BakedQuad>();var quadLayers=new IdentityHashMap<BakedQuad,RenderType>();var random=RandomSource.create(42);Sprite replacement=properties.get("textureAsset");
        if(mesh!=null){quads.addAll(mesh.getQuads(null,null,random));replacement=null;if(kind.equals("block"))for(var layer:mesh.getRenderTypes(null,random,net.neoforged.neoforge.client.model.data.ModelData.EMPTY))for(var quad:mesh.getQuads(null,null,random,net.neoforged.neoforge.client.model.data.ModelData.EMPTY,layer))quadLayers.put(quad,layer);}
        else if(itemQuads!=null)quads.addAll(itemQuads);
        else{
            if(state.getRenderShape()!=net.minecraft.world.level.block.RenderShape.MODEL){
                String block=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                if(com.reality.core.creator.appearance.NativeBlockTexturePolicy.materialPrefix(block)==null)throw new IllegalArgumentException("此特殊方块的自定义贴图尚未适配；请在游戏核对");
                try(var scope=com.reality.neoforge.client.render.block.NativeBlockTextureScope.preview(block,replacement)){Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state,pose,gui.bufferSource(),15728880,OverlayTexture.NO_OVERLAY);}return true;
            }
            var nativeModel=Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
            for(var layer:nativeModel.getRenderTypes(state,random,net.neoforged.neoforge.client.model.data.ModelData.EMPTY)){
                int start=quads.size();for(var side:Direction.values()){random.setSeed(42);quads.addAll(nativeModel.getQuads(state,side,random,net.neoforged.neoforge.client.model.data.ModelData.EMPTY,layer));}random.setSeed(42);quads.addAll(nativeModel.getQuads(state,null,random,net.neoforged.neoforge.client.model.data.ModelData.EMPTY,layer));for(int i=start;i<quads.size();i++)quadLayers.put(quads.get(i),layer);
            }
        }
        for(var original:quads){var sprite=replacement==null?original.getSprite():replacement;var quad=original;if(replacement!=null&&original.getSprite()!=sprite){var v=original.getVertices().clone();var old=original.getSprite();int stride=v.length/4;for(int i=0;i<4;i++){int at=i*stride+4;v[at]=Float.floatToRawIntBits((Float.intBitsToFloat(v[at])-old.getU0())/(old.getU1()-old.getU0()));v[at+1]=Float.floatToRawIntBits((Float.intBitsToFloat(v[at+1])-old.getV0())/(old.getV1()-old.getV0()));}quad=new BakedQuad(v,-1,original.getDirection(),sprite,original.isShade(),original.hasAmbientOcclusion());}
            var layer=quadLayers.get(original);var render=layer==RenderType.solid()?RenderType.entitySolid(sprite.atlasLocation()):layer==RenderType.cutout()||layer==RenderType.cutoutMipped()?RenderType.entityCutout(sprite.atlasLocation()):RenderType.entityTranslucent(sprite.atlasLocation());
            gui.bufferSource().getBuffer(render).putBulkData(pose.last(),quad,1,1,1,1,15728880,OverlayTexture.NO_OVERLAY,false);
        }return true;
    }
    public void close(){for(var sprite:textures)sprite.close();textures.clear();properties.clear();mesh=null;itemQuads=null;}
    static void clear(){ready.values().forEach(EditorPreviewAssets::close);ready.clear();preparing.values().forEach(f->f.cancel(false));preparing.clear();}
}

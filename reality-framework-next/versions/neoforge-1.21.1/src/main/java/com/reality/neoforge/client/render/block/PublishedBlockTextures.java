package com.reality.neoforge.client.render.block;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.neoforge.client.resource.ClientPublishedItemAssets;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import java.util.List;

/** Retextures native geometry only. No decoding, rules, new light policy, or overlay pass.
 * Cache keys retain the baked quad/sprite identities and are bounded across all observers.
 * A new resource bake discards these caches, including references into the old atlas. */
public final class PublishedBlockTextures {
    public static final ModelProperty<TextureAtlasSprite> TEXTURE = new ModelProperty<>();
    public static final ModelProperty<BakedModel> MODEL = new ModelProperty<>();
    private record QuadKey(BakedQuad quad, TextureAtlasSprite sprite) {}
    private record ModelKey(BakedModel model, TextureAtlasSprite sprite) {}
    private static final Cache<QuadKey,BakedQuad> QUADS=CacheBuilder.newBuilder()
            .maximumWeight(8*1024*1024)
            .weigher((QuadKey key,BakedQuad value)->192+value.getVertices().length*4).build();
    private static final Cache<ModelKey,BakedModel> MODELS=CacheBuilder.newBuilder().maximumSize(512).build();
    private PublishedBlockTextures() {}

    public static void clear(){QUADS.invalidateAll();MODELS.invalidateAll();}
    public static ModelData withTexture(ModelData data,VisualAssetReference ref){
        var model=ref!=null&&ref.model()?ClientPublishedItemAssets.model(ref):null;
        if(model!=null||data.has(MODEL))data=data.derive().with(MODEL,model).build();
        var sprite=ClientPublishedItemAssets.blockSprite(ref);
        if(sprite==null&&!data.has(TEXTURE))return data;
        return data.derive().with(TEXTURE,sprite).build();
    }
    public static List<BakedQuad> quads(List<BakedQuad> source,ModelData data){
        return quads(source,data.get(TEXTURE));
    }
    static List<BakedQuad> quads(List<BakedQuad> source,TextureAtlasSprite sprite){
        if(sprite==null||source.isEmpty())return source;
        return source.stream().map(q->quad(q,sprite)).toList();
    }
    static BakedQuad quad(BakedQuad source,TextureAtlasSprite sprite){
        if(source.getSprite()==sprite&&!source.isTinted())return source;
        var key=new QuadKey(source,sprite);var cached=QUADS.getIfPresent(key);if(cached!=null)return cached;
        var old=source.getSprite();
        var vertices=remapVertices(source.getVertices(),old.getU0(),old.getU1(),old.getV0(),old.getV1(),sprite.getU0(),sprite.getU1(),sprite.getV0(),sprite.getV1());
        if(vertices==null)return source;
        // Imported pixels are authored colors, not vanilla grayscale biome-color masks.
        var result=new BakedQuad(vertices,-1,source.getDirection(),sprite,source.isShade(),source.hasAmbientOcclusion());
        QUADS.put(key,result);return result;
    }
    static int[] remapVertices(int[] source,float u0,float u1,float v0,float v1,float targetU0,float targetU1,float targetV0,float targetV1){
        // BLOCK's first UV is two floats after XYZ + packed color. Preserve every other
        // vertex field, including normals/light, and preserve authored per-face UV orientation.
        int stride=source.length/4;
        if(source.length%4!=0||stride<6||u1==u0||v1==v0)return null;
        var vertices=source.clone();
        for(int vertex=0;vertex<4;vertex++){
            int uv=vertex*stride+4;
            vertices[uv]=Float.floatToRawIntBits(targetU0+(targetU1-targetU0)*(Float.intBitsToFloat(vertices[uv])-u0)/(u1-u0));
            vertices[uv+1]=Float.floatToRawIntBits(targetV0+(targetV1-targetV0)*(Float.intBitsToFloat(vertices[uv+1])-v0)/(v1-v0));
        }
        return vertices;
    }
    public static BakedModel itemModel(BakedModel target,VisualAssetReference ref){
        var sprite=ClientPublishedItemAssets.blockSprite(ref);return sprite==null?target:wrap(target,sprite);
    }
    private static BakedModel wrap(BakedModel target,TextureAtlasSprite sprite){
        if(target.isCustomRenderer())return target;
        if(target instanceof TexturedModel textured&&textured.sprite==sprite)return target;
        var key=new ModelKey(target,sprite);var cached=MODELS.getIfPresent(key);if(cached!=null)return cached;
        var result=new TexturedModel(target,sprite);MODELS.put(key,result);return result;
    }
    private static final class TexturedModel extends BakedModelWrapper<BakedModel> {
        private final TextureAtlasSprite sprite;
        private TexturedModel(BakedModel target,TextureAtlasSprite sprite){super(target);this.sprite=sprite;}
        @Override public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random){return quads(originalModel.getQuads(state,side,random),sprite);}
        @Override public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random,ModelData data,RenderType layer){return quads(originalModel.getQuads(state,side,random,data,layer),sprite);}
        @Override public TextureAtlasSprite getParticleIcon(){return sprite;}
        @Override public TextureAtlasSprite getParticleIcon(ModelData data){return sprite;}
        @Override public BakedModel applyTransform(ItemDisplayContext context,PoseStack poses,boolean left){return wrap(originalModel.applyTransform(context,poses,left),sprite);}
        @Override public List<BakedModel> getRenderPasses(ItemStack stack,boolean fabulous){return originalModel.getRenderPasses(stack,fabulous).stream().map(m->wrap(m,sprite)).toList();}
    }
}

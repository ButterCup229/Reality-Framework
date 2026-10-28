package com.reality.neoforge.client.render.block;

import com.reality.core.creator.appearance.NativeBlockTexturePolicy;
import com.reality.core.creator.appearance.VisualAssetReference;

import com.reality.neoforge.client.resource.ClientPublishedItemAssets;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

/** Exact render-call scope; never changes shared Material caches or the vanilla atlas. */
public final class NativeBlockTextureScope implements AutoCloseable {
    private static NativeBlockTextureScope current;
    private final NativeBlockTextureScope previous;
    private final String prefix;
    private final TextureAtlasSprite sprite;
    private NativeBlockTextureScope(String block,VisualAssetReference ref){
        this(block,ClientPublishedItemAssets.blockSprite(ref));
    }
    private NativeBlockTextureScope(String block,TextureAtlasSprite texture){previous=current;prefix=NativeBlockTexturePolicy.materialPrefix(block);sprite=texture;current=this;}
    public static NativeBlockTextureScope preview(String block,TextureAtlasSprite texture){return new NativeBlockTextureScope(block,texture);}
    public static NativeBlockTextureScope push(String block,VisualAssetReference ref){return new NativeBlockTextureScope(block,ref);}
    public static TextureAtlasSprite sprite(ResourceLocation original){return current!=null&&current.sprite!=null&&current.prefix!=null&&original.getNamespace().equals("minecraft")&&original.getPath().startsWith(current.prefix)?current.sprite:null;}
    @Override public void close(){if(current==this)current=previous;}
}

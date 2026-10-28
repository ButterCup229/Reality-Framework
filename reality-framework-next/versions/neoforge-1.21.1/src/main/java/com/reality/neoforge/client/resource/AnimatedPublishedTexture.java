package com.reality.neoforge.client.resource;

import com.mojang.blaze3d.platform.NativeImage;
import com.reality.core.creator.appearance.TextureAnimation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.Tickable;

/** One shared GPU texture per content hash. No per-entity images or render-time uploads. */
final class AnimatedPublishedTexture extends DynamicTexture implements Tickable {
    private final NativeImage sheet;
    private final TextureAnimation animation;
    private int frame;
    private boolean closed;
    AnimatedPublishedTexture(NativeImage sheet,TextureAnimation animation){super(first(sheet,animation));this.sheet=sheet;this.animation=animation;}
    private static NativeImage first(NativeImage sheet,TextureAnimation animation){
        var image=new NativeImage(animation.frameWidth(),animation.frameHeight(),false);copy(sheet,image,animation,0);return image;
    }
    private static void copy(NativeImage sheet,NativeImage image,TextureAnimation animation,int frame){
        int columns=sheet.getWidth()/animation.frameWidth(),sx=frame%columns*animation.frameWidth(),sy=frame/columns*animation.frameHeight();
        sheet.copyRect(image,sx,sy,0,0,animation.frameWidth(),animation.frameHeight(),false,false);
    }
    @Override public void tick(){
        var mc=Minecraft.getInstance();if(closed||mc.level==null||mc.isPaused())return;
        int next=animation.frame(mc.level.getGameTime());if(next==frame)return;
        copy(sheet,getPixels(),animation,next);upload();frame=next;
    }
    @Override public void close(){if(closed)return;closed=true;sheet.close();super.close();}
}

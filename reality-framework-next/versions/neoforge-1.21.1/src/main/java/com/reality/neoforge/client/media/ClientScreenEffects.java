package com.reality.neoforge.client.media;

import com.reality.common.creator.media.MediaPackage;
import com.reality.common.creator.media.ScreenEffectLayer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.resource.ResourceId;
import com.reality.neoforge.client.resource.NeoForgeClientResourceManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;

/** Pure HUD overlays. Static textures are decoded once, never on every lease renewal or frame. */
final class ClientScreenEffects {
    private record Key(String source,String channel){}
    private static final Map<Key,Layer> layers=new LinkedHashMap<>();
    private static final class Layer {
        final Key key;final ScreenEffectLayer state;final long requested=System.nanoTime();
        long retry;boolean busy,closed;DynamicTexture texture;ResourceLocation textureId;int width,height;
        Layer(Key key,CanvasMediaAction action){this.key=key;state=new ScreenEffectLayer(action);}
        void close(){closed=true;if(textureId!=null)Minecraft.getInstance().getTextureManager().release(textureId);texture=null;}
    }
    static void accept(String source,CanvasMediaAction action){
        var key=new Key(source,action.channel());var layer=layers.get(key);
        if(layer!=null){var old=layer.state.action();if(old.screen().type().equals(action.screen().type())&&old.hash().equals(action.hash())&&old.screen().edge()==action.screen().edge()){
            layer.state.renew(action);return;
        }layer.close();layers.remove(key);}
        if(layers.size()>=16){ClientMediaPlayback.warn("屏幕效果已达 16 层，本次未加入");return;}
        layers.put(key,new Layer(key,action));
    }
    static void stopSource(String source){layers.entrySet().removeIf(e->{if(!e.getKey().source().equals(source))return false;e.getValue().close();return true;});}
    static void clear(){WorldColorFilter.clear();layers.values().forEach(Layer::close);layers.clear();}
    static void update(double delta){
        long now=System.nanoTime();
        for(var layer:List.copyOf(layers.values())){
            boolean filter=layer.state.action().screen().type().equals("filter");
            if(filter||layer.texture!=null||layer.state.action().screen().sustained())layer.state.advance(delta);
            if(layer.state.expired()){remove(layer);continue;}
            if(!filter&&layer.texture==null&&!layer.busy&&now>=layer.retry){
                if(now-layer.requested>60_000_000_000L){fail(layer,"素材下载或解码超时");continue;}
                load(layer);
            }
        }
    }
    private static void remove(Layer layer){layers.remove(layer.key,layer);layer.close();}
    private static void fail(Layer layer,String message){ClientMediaPlayback.warn("屏幕效果跳过："+message);remove(layer);}
    private static void load(Layer layer){
        var a=layer.state.action();var manager=NeoForgeClientResourceManager.getInstance();var cache=manager.getCache();
        ResourceId id=a.hasResource()?ResourceId.parse(a.resource()):null;
        if(id!=null&&(cache==null||manager.getLatestManifest().find(id).filter(d->d.hash().equals(a.hash())).isEmpty()||!cache.hasResource(id,a.hash()))){layer.retry=System.nanoTime()+500_000_000L;return;}
        layer.busy=true;
        try{ClientMediaPlayback.decode(()->{
            NativeImage image=null;Exception failure=null;
            try{
                if(id==null)image=vignette(a.screen().edge());
                else{var media=MediaPackage.read(cache.getResource(id,a.hash()).orElseThrow(()->new IOException("缓存校验失败")));if(!media.kind().equals("image"))throw new IOException("屏幕素材必须为静态图片");image=ClientMediaPlayback.decodeFrame(media,0);}
            }catch(Exception error){failure=error;}
            var decoded=image;var error=failure;
            Minecraft.getInstance().execute(()->{
                if(layer.closed){if(decoded!=null)decoded.close();return;}layer.busy=false;
                if(error!=null){fail(layer,error.getMessage());return;}
                if(id!=null&&(manager.getCache()!=cache||manager.getLatestManifest().find(id).filter(d->d.hash().equals(a.hash())).isEmpty())){decoded.close();fail(layer,"素材授权已变化");return;}
                layer.width=decoded.getWidth();layer.height=decoded.getHeight();layer.texture=new DynamicTexture(decoded);layer.textureId=Minecraft.getInstance().getTextureManager().register("reality_screen",layer.texture);
            });
        });}catch(RejectedExecutionException error){layer.busy=false;layer.retry=System.nanoTime()+500_000_000L;}
    }
    private static NativeImage vignette(double edge){
        var image=new NativeImage(256,256,false);double inner=1-edge/50;
        for(int y=0;y<256;y++)for(int x=0;x<256;x++){
            double nx=(x-127.5)/127.5,ny=(y-127.5)/127.5,t=Math.max(0,Math.min(1,(Math.sqrt(nx*nx+ny*ny)-inner)/(1-inner)));t=t*t*(3-2*t);
            image.setPixelRGBA(x,y,((int)Math.round(255*t)<<24)|0xffffff);
        }return image;
    }
    // LinkedHashMap order is also the compositing order. Untextured filters bypass HUD drawing.
    static boolean collectFilters(WorldColorFilter.Transform transform) {
        transform.reset();
        boolean active = false;
        for (var layer : layers.values()) {
            var screen = layer.state.action().screen();
            if (screen.type().equals("filter"))
                active |= transform.append(screen.color(), screen.saturation(), layer.state.opacity());
        }
        return active;
    }
    static void render(GuiGraphics g){
        for(var layer:layers.values())if(layer.textureId!=null&&layer.state.opacity()>0){
            var a=layer.state.action();int color=a.screen().type().equals("image")?0xffffff:a.screen().color();
            int x=(int)Math.round(a.x()*g.guiWidth()/100),y=(int)Math.round(a.y()*g.guiHeight()/100),w=Math.max(1,(int)Math.round(a.width()*g.guiWidth()/100)),h=Math.max(1,(int)Math.round(a.height()*g.guiHeight()/100)),dw=w,dh=h;
            if(a.hasResource()&&!a.fit().equals("stretch")){double scale=a.fit().equals("cover")?Math.max(w/(double)layer.width,h/(double)layer.height):Math.min(w/(double)layer.width,h/(double)layer.height);dw=Math.max(1,(int)Math.round(layer.width*scale));dh=Math.max(1,(int)Math.round(layer.height*scale));}
            g.enableScissor(x,y,x+w,y+h);RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();g.setColor(((color>>16)&255)/255f,((color>>8)&255)/255f,(color&255)/255f,(float)layer.state.opacity());
            try{g.blit(layer.textureId,x+(w-dw)/2,y+(h-dh)/2,dw,dh,0,0,layer.width,layer.height,layer.width,layer.height);}
            finally{g.setColor(1,1,1,1);g.disableScissor();RenderSystem.disableBlend();}
        }
    }
    private ClientScreenEffects(){}
}

package com.reality.neoforge.client.media;

import com.reality.common.creator.media.MediaDecodeScope;
import com.reality.common.creator.media.MediaPackage;
import com.reality.common.creator.media.MediaPlaybackEnvelope;
import com.reality.common.creator.media.MediaPlaybackQueue;
import com.reality.common.creator.media.MediaStartBarrier;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.reality.core.resource.ResourceId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.resource.NeoForgeClientResourceManager;
import com.reality.neoforge.network.creator.MediaPlaybackPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;

/** No Screen, mouse handler or gameplay cancellation. Decoding never runs on the render thread. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class ClientMediaPlayback {
    private static final ThreadPoolExecutor decoder=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(16),r->{var t=new Thread(r,"Reality media decode");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    private static final Map<UUID,Playing> playing=new LinkedHashMap<>();
    private static final MediaPlaybackQueue queue=new MediaPlaybackQueue(new MediaPlaybackQueue.Listener(){
        public void start(MediaPlaybackQueue.Entry e){playing.put(e.id(),new Playing(e));}
        public void stop(UUID id){var p=playing.remove(id);if(p!=null)p.close();}
        public void stop(UUID id,double seconds){var p=playing.get(id);if(p==null)return;if(seconds<=0||!p.started||p.paused){stop(id);return;}double gain=p.gain();if(p.ending>=0)seconds=Math.min(seconds,p.ending);p.ending=seconds;p.endDuration=seconds;p.endGain=gain;
            // Repeated replacements cannot accumulate unbounded fading textures/audio streams.
            var tails=playing.values().stream().filter(v->v.ending>=0).toList();for(int i=0;i<tails.size()-8;i++)stop(tails.get(i).entry.id());}
        public void pause(UUID id){var p=playing.get(id);if(p==null||p.paused)return;p.paused=true;if(p.sound!=null){Minecraft.getInstance().getSoundManager().stop(p.sound);p.sound=null;}}
        public void resume(UUID id){var p=playing.get(id);if(p==null||!p.paused)return;p.paused=false;if(p.started&&p.media!=null)startAudio(p);}
        public void control(MediaPlaybackQueue.Entry command){for(var p:List.copyOf(playing.values()))if(p.ending>=0&&p.entry.channel().equals(command.channel())){
            switch(command.action().mode()){case "stop"->stop(p.entry.id(),command.action().fadeOut());case "pause"->pause(p.entry.id());case "resume"->resume(p.entry.id());default->{}}
        }}
    });
    private static long last=System.nanoTime();
    private static final class Playing{
        final MediaPlaybackQueue.Entry entry;final MediaDecodeScope tasks=new MediaDecodeScope(decoder);final long requested=System.nanoTime();long retry;double elapsed,lifetime,ending=-1,endDuration,endGain;volatile boolean closed;boolean busy,started,paused;MediaPackage media;int frame=-1;DynamicTexture texture;ResourceLocation textureId;MediaPcmSound sound;
        Playing(MediaPlaybackQueue.Entry entry){this.entry=entry;}
        double duration(){return media.kind().equals("image")?entry.action().duration():media.seconds;}
        double gain(){var a=entry.action();if(ending>=0)return endDuration<=0?0:endGain*Math.max(0,ending/endDuration);return MediaPlaybackEnvelope.gain(lifetime,elapsed,duration(),a.loop(),a.fadeIn(),a.fadeOut());}
        void close(){closed=true;tasks.close();if(sound!=null)Minecraft.getInstance().getSoundManager().stop(sound);if(textureId!=null)Minecraft.getInstance().getTextureManager().release(textureId);texture=null;media=null;}
    }
    public static void accept(MediaPlaybackPayload command){
        if(Minecraft.getInstance().level==null)return;
        if(command.operation().equals("stop_all"))clear();else if(command.operation().equals("stop_source")){queue.stopSource(command.source());for(var p:List.copyOf(playing.values()))if(p.entry.source().equals(command.source())){playing.remove(p.entry.id());p.close();}ClientScreenEffects.stopSource(command.source());ClientGameSoundEffects.stopSource(command.source());}
        else if(command.action().gameSound()!=null)ClientGameSoundEffects.accept(command.source(),command.action());
        else if(command.action().screen()!=null)ClientScreenEffects.accept(command.source(),command.action());
        else if(!queue.submit(new MediaPlaybackQueue.Entry(command.id(),command.source(),command.action())))warn("播放容量已满，本次媒体未加入（最多 8 个同时播放、32 个排队）");
    }
    public static void acceptBatch(com.reality.neoforge.network.creator.MediaPlaybackBatchPayload batch){
        if(Minecraft.getInstance().level==null)return;
        int index=0;var entries=new ArrayList<MediaPlaybackQueue.Entry>();
        for(var action:batch.actions()){
            UUID id=UUID.nameUUIDFromBytes((batch.id()+":"+index++).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if(action.screen()==null&&action.gameSound()==null)entries.add(new MediaPlaybackQueue.Entry(id,batch.source(),action,batch.id()));
        }
        if(!queue.submitBatch(entries)){warn("播放容量已满，本组视听素材均未加入（最多 8 个同时播放、32 个排队）");return;}
        for(var action:batch.actions()){if(action.screen()!=null)ClientScreenEffects.accept(batch.source(),action);else if(action.gameSound()!=null)ClientGameSoundEffects.accept(batch.source(),action);}
    }
    public static void clear(){com.reality.neoforge.compat.voice.ClientVoiceState.clear();queue.clear();for(var p:List.copyOf(playing.values()))p.close();playing.clear();ClientScreenEffects.clear();ClientGameSoundEffects.clear();last=System.nanoTime();}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){clear();}
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){update();}
    private static void update(){
        var mc=Minecraft.getInstance();long now=System.nanoTime();double delta=Math.max(0,(now-last)/1e9);last=now;
        if(mc.level==null){clear();return;}
        ClientScreenEffects.update(mc.isPaused()?0:delta);ClientGameSoundEffects.update(mc.isPaused()?0:delta);
        for(var p:List.copyOf(playing.values())){
            if(p.closed)continue;
            if(p.ending>=0){
                if(!mc.isPaused()&&!p.paused){p.ending-=delta;p.elapsed+=delta;}
                if(p.ending<=0||p.elapsed>=p.duration()&&!p.entry.action().loop()){playing.remove(p.entry.id());p.close();continue;}
                if(p.elapsed>=p.duration()){p.elapsed%=p.duration();startAudio(p);}
                if(p.sound!=null)p.sound.gain(p.gain());if(p.media.frameCount()>0)frame(p,Math.min(p.media.frameCount()-1,(int)(p.elapsed*p.media.fps)));continue;
            }
            if(p.media==null){if(now-p.requested>60_000_000_000L){fail(p,"素材下载或解码超时");continue;}if(!p.busy&&now>=p.retry)load(p);continue;}
            if(!p.started){if(p.media.frameCount()>0&&p.texture==null)frame(p,0);continue;}
            if(!mc.isPaused()&&!p.paused){p.elapsed+=delta;p.lifetime+=delta;}
            double duration=p.duration();
            if(p.elapsed>=duration){if(p.entry.action().loop()){p.elapsed%=duration;startAudio(p);}else{queue.complete(p.entry.id());continue;}}
            if(p.sound!=null)p.sound.gain(p.gain());
            if(p.media.frameCount()>0)frame(p,Math.min(p.media.frameCount()-1,(int)(p.elapsed*p.media.fps)));
        }
        for(var p:prepareStarts(false))startAudio(p);
        double mediaPower=0;
        for(var p:playing.values())if(p.started&&p.sound!=null&&!p.closed){double level=p.sound.playbackLevel(p.elapsed,mc.isPaused()||p.paused);mediaPower+=level*level;}
        double master=mc.options.getSoundSourceVolume(net.minecraft.sounds.SoundSource.MASTER);
        ClientAudioSidechains.BUS.mediaLevel(Math.sqrt(mediaPower)*master*ClientGameSoundEffects.current("media").gain());
    }
    // 同组图片／视频首帧就绪后才启动对应声音，避免音频先响而画面仍在解码。
    // 后台只解码；播放状态与纹理操作回客户端线程，覆盖绘制不创建接管玩家输入的 Screen。
    private static List<Playing> prepareStarts(boolean rendering){
        if(Minecraft.getInstance().isPaused())return List.of();
        var waiting=playing.values().stream().filter(p->!p.started&&!p.closed).toList();
        var groups=MediaStartBarrier.ready(waiting.stream().map(p->new MediaStartBarrier.Track<>(MediaStartBarrier.scope(p.entry),!p.paused&&p.media!=null&&(p.media.frameCount()==0||p.texture!=null),!p.entry.action().kind().equals("audio"))).toList(),rendering);
        var result=new ArrayList<Playing>();for(var p:waiting)if(groups.contains(MediaStartBarrier.scope(p.entry))){p.started=true;p.elapsed=0;result.add(p);}return result;
    }
    private static void startAudio(Playing p){if(p.sound!=null)Minecraft.getInstance().getSoundManager().stop(p.sound);if(!p.paused&&p.media.audioLength>0&&p.entry.action().volume()>0){p.sound=new MediaPcmSound(p.media,p.entry.action().volume(),p.elapsed,p.entry.action().audioEffects());p.sound.gain(p.gain());Minecraft.getInstance().getSoundManager().play(p.sound);}}
    private static void load(Playing p){
        var manager=NeoForgeClientResourceManager.getInstance();var cache=manager.getCache();var a=p.entry.action();var id=ResourceId.parse(a.resource());var descriptor=manager.getLatestManifest().find(id).orElse(null);
        if(cache==null||descriptor==null||!descriptor.hash().equals(a.hash())||!cache.hasResource(id,a.hash())){p.retry=System.nanoTime()+500_000_000L;return;}
        p.busy=true;
        try{p.tasks.execute(()->{if(p.closed)return;MediaPackage media=null;Exception failure=null;try{var bytes=cache.getResource(id,a.hash()).orElseThrow(()->new IOException("缓存校验失败"));if(p.closed)return;media=MediaPackage.read(bytes);if(!media.kind().equals(a.kind()))throw new IOException("媒体类型不符");}catch(Exception e){failure=e;}if(p.closed)return;var decoded=media;var error=failure;
            Minecraft.getInstance().execute(()->{if(p.closed)return;p.busy=false;if(error!=null){fail(p,error.getMessage());return;}if(manager.getCache()!=cache||manager.getLatestManifest().find(id).filter(d->d.hash().equals(a.hash())).isEmpty()){fail(p,"媒体授权已变化");return;}p.media=decoded;});});}catch(RejectedExecutionException e){p.busy=false;p.retry=System.nanoTime()+500_000_000L;}
    }
    private static void frame(Playing p,int index){
        if(p.busy||index==p.frame)return;var media=p.media;p.busy=true;
        try{p.tasks.execute(()->{if(p.closed)return;NativeImage image=null;Exception failure=null;try{image=decodeFrame(media,index,()->p.closed);}catch(Exception e){failure=e;}if(p.closed){if(image!=null)image.close();return;}var decoded=image;var error=failure;
            Minecraft.getInstance().execute(()->{if(p.closed){if(decoded!=null)decoded.close();return;}p.busy=false;if(error!=null){fail(p,error.getMessage());return;}
                if(p.texture==null){p.texture=new DynamicTexture(decoded);p.textureId=Minecraft.getInstance().getTextureManager().register("reality_media",p.texture);}else{try{p.texture.getPixels().copyFrom(decoded);p.texture.upload();}finally{decoded.close();}}p.frame=index;
            });});}catch(RejectedExecutionException e){p.busy=false;}
    }
    static void decode(Runnable work){decoder.execute(work);}
    static NativeImage decodeFrame(MediaPackage media,int index)throws IOException{
        return decodeFrame(media,index,()->false);
    }
    private static NativeImage decodeFrame(MediaPackage media,int index,java.util.function.BooleanSupplier cancelled)throws IOException{
        // NativeImage.read in 1.21.1 only accepts PNG headers. The media importer also emits JPEG.
        try(var input=new ByteArrayInputStream(media.frame(index))){
            if(cancelled.getAsBoolean())throw new IOException("媒体播放已结束");var source=ImageIO.read(input);
            if(source==null)throw new IOException("不支持的视频帧格式");
            try{
                if(cancelled.getAsBoolean())throw new IOException("媒体播放已结束");
                if(source.getWidth()!=media.width||source.getHeight()!=media.height)throw new IOException("视频帧尺寸与素材不符");
                var image=new NativeImage(media.width,media.height,false);
                try{
                    int[] pixels=source.getRGB(0,0,media.width,media.height,null,0,media.width);
                    for(int y=0;y<media.height;y++){
                        if(cancelled.getAsBoolean())throw new java.util.concurrent.CancellationException("Media playback ended");
                        for(int x=0;x<media.width;x++){
                            int argb=pixels[y*media.width+x];
                            image.setPixelRGBA(x,y,(argb&0xff00ff00)|((argb>>>16)&0xff)|((argb&0xff)<<16));
                        }
                    }
                    return image;
                }catch(RuntimeException|Error error){image.close();throw error;}
            }finally{source.flush();}
        }
    }
    public static void render(GuiGraphics g){
        update();var mc=Minecraft.getInstance();if(mc.level==null)return;var starting=prepareStarts(true);
        for(var p:List.copyOf(playing.values()))if(p.started&&p.textureId!=null){var a=p.entry.action();int sw=g.guiWidth(),sh=g.guiHeight(),x=(int)Math.round(a.x()*sw/100),y=(int)Math.round(a.y()*sh/100),w=Math.max(1,(int)Math.round(a.width()*sw/100)),h=Math.max(1,(int)Math.round(a.height()*sh/100));int dw=w,dh=h;
            if(a.animation()!=null){var bounds=a.animation().bounds(mc.getWindow().getWidth(),mc.getWindow().getHeight(),mc.getWindow().getGuiScale());x=bounds.x();y=bounds.y();w=bounds.width();h=bounds.height();dw=w;dh=h;}
            if(!a.fit().equals("stretch")){double scale=a.fit().equals("cover")?Math.max(w/(double)p.media.width,h/(double)p.media.height):Math.min(w/(double)p.media.width,h/(double)p.media.height);dw=Math.max(1,(int)Math.round(p.media.width*scale));dh=Math.max(1,(int)Math.round(p.media.height*scale));}
            g.enableScissor(x,y,x+w,y+h);RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();g.setColor(1,1,1,(float)(a.opacity()*p.gain()));
            try{g.blit(p.textureId,x+(w-dw)/2,y+(h-dh)/2,dw,dh,0,0,p.media.width,p.media.height,p.media.width,p.media.height);}finally{g.setColor(1,1,1,1);g.disableScissor();RenderSystem.disableBlend();}
        }
        // Submit the prepared first frame before starting any sound from the same synchronization group.
        if(!starting.isEmpty()){g.flush();for(var p:starting)startAudio(p);}
        ClientScreenEffects.render(g);
    }
    private static void fail(Playing p,String message){warn("媒体跳过："+message);var cancel=playing.values().stream().filter(other->MediaStartBarrier.affectedByFailure(p.entry,p.started,other.entry,other.started)).map(other->other.entry.id()).toList();for(var id:cancel){queue.complete(id);var tail=playing.remove(id);if(tail!=null)tail.close();}}
    static void warn(String text){RealityMod.LOGGER.warn("[Reality Media] {}",text);var mc=Minecraft.getInstance();if(mc.player!=null)mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(text),false);}
    private ClientMediaPlayback(){}
}

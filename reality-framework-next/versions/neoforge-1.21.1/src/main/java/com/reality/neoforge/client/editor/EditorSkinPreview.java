package com.reality.neoforge.client.editor;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.reality.common.creator.editor.EditorSkinPreviewRequest;
import com.reality.core.creator.appearance.YsmSkin;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.compat.ysm.YsmModelCatalog;
import com.reality.neoforge.compat.ysm.YsmPreviewScope;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Bounded, on-demand native render snapshots. Runs only on the client render thread. */
public final class EditorSkinPreview {
    public record Result(boolean ready,boolean pending,String image,String message,String revision) {
        public Result(boolean ready,boolean pending,String image,String message){this(ready,pending,image,message,"");}
    }
    private record Key(String source,String player,String model,String texture) {}
    private static final class Model implements AutoCloseable {
        final RemotePlayer player;
        final YsmPreviewScope scope;
        PlayerSkin skin;
        boolean fitted;
        float size=1,offsetX,offsetY;
        Model(PlayerSkin initial,YsmSkin ysm)throws ReflectiveOperationException {
            skin=initial;
            player=new RemotePlayer(Minecraft.getInstance().level,new GameProfile(UUID.randomUUID(),"RealityPreview")){
                @Override public PlayerSkin getSkin(){return skin;}
            };
            player.setId(-2_000_000_000);player.setPos(0,0,0);player.yBodyRot=player.yBodyRotO=180;
            player.yHeadRot=player.yHeadRotO=180;player.setYRot(180);player.yRotO=180;
            scope=new YsmPreviewScope(player,ysm);
        }
        public void close(){try{scope.close();}catch(ReflectiveOperationException|RuntimeException e){RealityMod.LOGGER.warn("Editor preview cleanup failed: {}",e.toString());}}
    }
    private static final Map<Key,Model> models=new LinkedHashMap<>(8,.75f,true);
    private static final Map<String,CompletableFuture<PlayerSkin>> skins=new LinkedHashMap<>();
    private static TextureTarget target;
    private static Object level;
    private static long lastRender,lastUsed;
    private static final int WIDTH=400,HEIGHT=320;

    public static String json(String body) {
        try{return com.reality.common.creator.schema.CreatorJson.JSON.toJson(render(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(body,EditorSkinPreviewRequest.class)));}
        catch(Exception|LinkageError error){
            RealityMod.LOGGER.debug("Editor skin preview unavailable",error);
            return com.reality.common.creator.schema.CreatorJson.JSON.toJson(new Result(false,false,"","无法预览："+Objects.toString(error.getMessage(),error.getClass().getSimpleName())));
        }
    }
    public static Result render(EditorSkinPreviewRequest request)throws Exception {
        RenderSystem.assertOnRenderThread();var mc=Minecraft.getInstance();
        if(mc.level==null||mc.getConnection()==null||mc.player==null)return new Result(false,false,"","请在游戏中进入世界后打开编辑器");
        if(level!=mc.level){clear();level=mc.level;}
        long now=System.nanoTime();lastUsed=now;if(now-lastRender<30_000_000)return new Result(false,true,"","预览更新中…");lastRender=now;
        String who=request.player();String note="游戏原生皮肤预览";
        if(request.source().equals("online_random")){
            var candidates=mc.getConnection().getOnlinePlayers().stream().sorted(Comparator.comparing(p->p.getProfile().getName())).toList();
            if(candidates.isEmpty())return new Result(false,false,"","当前没有在线皮肤来源");
            who=candidates.getFirst().getProfile().getId().toString();note="随机来源示例："+candidates.getFirst().getProfile().getName()+"（不执行规则抽取）";
        }
        PlayerSkin skin=mc.getConnection().getPlayerInfo(mc.player.getUUID()).getSkin();
        if(!request.source().equals("ysm")&&!who.isBlank()){
            var info=who.length()==36?mc.getConnection().getPlayerInfo(UUID.fromString(who)):mc.getConnection().getPlayerInfo(who);
            if(info!=null){skin=info.getSkin();if(!request.source().equals("online_random"))note="游戏当前皮肤："+info.getProfile().getName();}
            else{
                var future=skins.get(who);
                if(future==null){
                    var profile=who.length()==36?SkullBlockEntity.fetchGameProfile(UUID.fromString(who)):SkullBlockEntity.fetchGameProfile(who);
                    future=profile.thenComposeAsync(p->p.isPresent()?mc.getSkinManager().getOrLoad(p.get()):CompletableFuture.completedFuture(null),mc).exceptionally(e->null);
                    if(skins.size()>=8)skins.remove(skins.keySet().iterator().next());skins.put(who,future);
                }
                if(!future.isDone())return new Result(false,true,"","正在通过原版服务加载玩家皮肤…");
                skin=future.getNow(null);if(skin==null)return new Result(false,false,"","未找到该玩家皮肤；请核对用户名／UUID 后刷新");
                note="指定玩家原始皮肤："+who;
            }
        }
        if(request.source().equals("ysm")){
            var catalog=JsonParser.parseString(YsmModelCatalog.json()).getAsJsonObject();
            if(!catalog.get("supported").getAsBoolean())return new Result(false,false,"",catalog.get("message").getAsString());
            boolean found=false;for(var id:catalog.getAsJsonArray("models"))if(request.model().equals(id.getAsString()))found=true;
            if(!found)return new Result(false,false,"","所选 YSM 模型尚未在游戏加载，先安装／同步后刷新");
            note="YSM 原生渲染 · "+request.model()+" / "+request.texture();
        }
        YsmSkin selected=request.source().equals("ysm")?new YsmSkin(request.model(),request.texture()):null;
        if(request.source().equals("original")){
            final String identity=who;var source=identity.isBlank()?mc.player:mc.level.players().stream().filter(p->p.getUUID().toString().equals(identity)||p.getGameProfile().getName().equalsIgnoreCase(identity)).findFirst().orElse(null);
            if(source!=null){selected=YsmPreviewScope.personal(source);if(selected!=null)note="玩家个人 YSM 原始外观 · "+selected.model()+" / "+selected.texture();}
        }
        var key=new Key(request.source(),who,selected==null?"":selected.model(),selected==null?"":selected.texture());var model=models.get(key);
        if(model==null){model=new Model(skin,selected);models.put(key,model);
            while(models.size()>8)models.remove(models.keySet().iterator().next()).close();}
        model.skin=skin;
        model.player.tickCount=request.animated()?mc.player.tickCount:0;
        if(!model.scope.ready())return new Result(false,true,"","YSM 正在准备模型与贴图…");
        final Model chosen=model;
        String revision=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest((key.toString()+skin+request.yaw()+"/"+request.pitch()+"/"+request.zoom()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        if(!request.animated()&&revision.equals(request.known()))return new Result(true,false,"",note,revision);
        String png=chosen.scope.render(()->snapshot(chosen,request));
        return new Result(true,false,png,note+"；仅预览，不修改玩家皮肤或发布规则",revision);
    }
    static Result custom(PlayerSkin skin,String asset,double yaw,double pitch,double zoom,boolean animated)throws Exception{
        var mc=Minecraft.getInstance();if(level!=mc.level){clear();level=mc.level;}lastUsed=System.nanoTime();
        var key=new Key("custom",asset,"","");var model=models.get(key);if(model==null){model=new Model(skin,null);models.put(key,model);while(models.size()>8)models.remove(models.keySet().iterator().next()).close();}model.skin=skin;model.player.tickCount=animated?mc.player.tickCount:0;
        var request=new EditorSkinPreviewRequest("original","","","default",yaw,pitch,zoom,animated);var chosen=model;
        return new Result(true,false,chosen.scope.render(()->snapshot(chosen,request)),"MC 原生渲染 · 自定义玩家皮肤；仅预览");
    }
    public static void idle(){if(lastUsed!=0&&System.nanoTime()-lastUsed>30_000_000_000L){clear();lastUsed=0;}}
    private static String snapshot(Model model,EditorSkinPreviewRequest request) {
        if(!model.fitted){
            var neutral=new EditorSkinPreviewRequest(request.source(),request.player(),request.model(),request.texture(),25,8,1);
            for(int attempt=0;attempt<7;attempt++)try(var pixels=draw(model,neutral)){
                int minX=WIDTH,minY=HEIGHT,maxX=-1,maxY=-1;
                for(int y=0;y<HEIGHT;y++)for(int x=0;x<WIDTH;x++)if((pixels.getPixelRGBA(x,y)>>>24)>16){minX=Math.min(minX,x);minY=Math.min(minY,y);maxX=Math.max(maxX,x);maxY=Math.max(maxY,y);}
                if(maxX<minX)throw new IllegalStateException("所选模型没有生成可见像素；请检查模型与贴图是否就绪");
                if(minX<=1||minY<=1||maxX>=WIDTH-2||maxY>=HEIGHT-2){model.size*=.5f;continue;}
                float fit=Math.min((WIDTH-32f)/(maxX-minX+1),(HEIGHT-36f)/(maxY-minY+1));
                model.size*=fit;model.offsetX=(WIDTH/2f-(minX+maxX)/2f)*fit;model.offsetY=(HEIGHT/2f-(minY+maxY)/2f)*fit;model.fitted=true;break;
            }
            if(!model.fitted)throw new IllegalStateException("模型尺寸无法自动取景，请检查模型比例");
        }
        try(var pixels=draw(model,request)){return "data:image/png;base64,"+Base64.getEncoder().encodeToString(pixels.asByteArray());}
        catch(java.io.IOException e){throw new IllegalStateException("预览图片编码失败",e);}
    }
    private static NativeImage draw(Model model,EditorSkinPreviewRequest request) {
        var mc=Minecraft.getInstance();var projection=new Matrix4f(RenderSystem.getProjectionMatrix());var sorting=RenderSystem.getVertexSorting();
        var view=RenderSystem.getModelViewStack();int draw=GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING),read=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);int[] viewport=new int[4];GL11.glGetIntegerv(GL11.GL_VIEWPORT,viewport);
        var dispatcher=mc.getEntityRenderDispatcher();var camera=new Quaternionf(dispatcher.cameraOrientation());
        view.pushMatrix();var state=new EditorPreviewGlState();
        try(var allocator=new ByteBufferBuilder(262144)){
            if(target==null)target=new TextureTarget(WIDTH,HEIGHT,true,Minecraft.ON_OSX);
            target.setClearColor(0,0,0,0);target.clear(Minecraft.ON_OSX);target.bindWrite(true);
            view.identity();RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0,WIDTH,HEIGHT,0,-1000,1000),VertexSorting.ORTHOGRAPHIC_Z);
            RenderSystem.setShaderColor(1,1,1,1);RenderSystem.enableDepthTest();
            var buffers=MultiBufferSource.immediate(allocator);var gui=new GuiGraphics(mc,buffers);
            var rotation=new Quaternionf().rotateZ((float)Math.PI).rotateX((float)Math.toRadians(request.pitch())).rotateY((float)Math.toRadians(request.yaw()));
            InventoryScreen.renderEntityInInventory(gui,(float)(WIDTH/2f+model.offsetX*request.zoom()),(float)(HEIGHT/2f+model.offsetY*request.zoom()),(float)(125*model.size*request.zoom()),new Vector3f(0,.9f,0),rotation,new Quaternionf(),model.player);
            gui.flush();
            int texture=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            var pixels=new NativeImage(WIDTH,HEIGHT,false);
            try{
                RenderSystem.bindTexture(target.getColorTextureId());pixels.downloadTexture(0,false);pixels.flipY();
                return pixels;
            }catch(RuntimeException|Error e){pixels.close();throw e;
            }finally{RenderSystem.bindTexture(texture);}
        }catch(Exception e){throw new IllegalStateException("模型渲染失败",e);}
        finally{
            dispatcher.setRenderShadow(true);dispatcher.overrideCameraOrientation(camera);
            view.popMatrix();RenderSystem.applyModelViewMatrix();RenderSystem.setProjectionMatrix(projection,sorting);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,draw);GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);RenderSystem.viewport(viewport[0],viewport[1],viewport[2],viewport[3]);
            state.close();
        }
    }
    public static void clear(){models.values().forEach(Model::close);models.clear();skins.clear();level=null;lastRender=0;if(target!=null){target.destroyBuffers();target=null;}}
    private EditorSkinPreview(){}
}

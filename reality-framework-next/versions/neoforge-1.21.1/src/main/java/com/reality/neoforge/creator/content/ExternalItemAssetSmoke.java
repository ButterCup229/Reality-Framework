package com.reality.neoforge.creator.content;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.render.item.*;
import com.reality.neoforge.client.resource.*;
import com.reality.neoforge.client.state.ClientItemBlueprintCache;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.item.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import java.util.*;

/** Opt-in isolated-world actual publish/transfer/native-bake check. Never included in a release. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class ExternalItemAssetSmoke {
    private static int phase=-1,ticks;
    private static volatile Throwable failure;
    private static volatile boolean serverDone;
    private static JsonObject document;
    private static long automaticReloads;
    private static ItemStack original;
    private static com.reality.core.creator.appearance.VisualAssetReference previousRef;
    private static boolean capture,drawn;
    private static boolean enabled(){return Boolean.getBoolean("reality.externalItemAssetSmoke");}
    public static void tick(Minecraft mc){
        if(!enabled())return;
        if(failure!=null)throw new AssertionError("Item assets QA failed",failure);
        if(phase==-1){
            if(Boolean.getBoolean("reality.externalAssetShaderQA"))try{
                var api=Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                check(Boolean.TRUE.equals(api.getMethod("isShaderPackInUse").invoke(api.getMethod("getInstance").invoke(null))),"shader QA has no active shaderpack");
                check(!Boolean.TRUE.equals(Class.forName("net.irisshaders.iris.Iris").getMethod("isFallback").invoke(null)),"shader QA fell back");
            }catch(ReflectiveOperationException error){throw new AssertionError(error);}
            phase=0;server(()->{
            document=document();give();set(0);serverDone=true;
        });}
        if(++ticks>900)throw new AssertionError("Item assets QA timeout phase="+phase);
        if(!serverDone||mc.getOverlay()!=null)return;
        var stack=mc.player.getMainHandItem();
        if(BlueprintItem.id(stack).isEmpty())return;
        if(phase<=5){
            var view=ClientBlueprintView.resolve(stack).orElse(null);
            if(view==null||view.visualAsset()==null||ClientPublishedItemAssets.model(view.visualAsset())==null||!ClientPublishedItemAssets.idle())return;
            var ground=ClientBlueprintView.resolve(stack,com.reality.core.creator.content.ItemBlueprint.Form.GROUND).orElseThrow();
            check(ground.visualAsset()!=null&&ClientPublishedItemAssets.model(ground.visualAsset())!=null,"independent ground texture missing");
            var model=mc.getItemRenderer().getModel(stack,mc.level,mc.player,0);
            check(model==ClientPublishedItemAssets.model(view.visualAsset()),"native getModel bypassed texture");
            check(!model.isCustomRenderer(),"texture uses generated model, not a custom draw bypass");
            check(!model.getQuads(null,null,net.minecraft.util.RandomSource.create()).isEmpty(),"native sprite extrusion empty");
            if(ticks<15)return;
            if(phase==0){
                original=stack.copy();automaticReloads=ClientPublishedItemAssets.reloads();previousRef=view.visualAsset();
            }else if(phase==1){
                if(view.visualAsset().equals(previousRef))return;
                check(ClientPublishedItemAssets.reloads()==automaticReloads,"numeric stage switch reloaded resources");
                check(BlueprintItem.id(stack).equals(BlueprintItem.id(original)),"stage switch changed definition identity");
            }else if(phase==2){
                if(view.visualAsset().equals(previousRef))return;
                check(ClientPublishedItemAssets.reloads()==automaticReloads+1,"hot publication did not coalesce into one reload");
            }else if(phase==4){
                check(ClientPublishedItemAssets.reloads()==automaticReloads,"unchanged publication reloaded resources");
            }else if(phase==5){
                check(NeoForgeClientResourceManager.getInstance().getReadyManifestSnapshot().orElseThrow().availableIds()
                    .contains(com.reality.core.resource.ResourceId.parse(view.visualAsset().resource())),"all-cache-hit manifest not ready");
            }
            if(!capture&&!drawn){capture=true;return;}
            if(!drawn)return;drawn=false;ticks=0;phase++;
            switch(phase){
                case 1 -> server(()->set(1));
                case 2 -> {previousRef=view.visualAsset();server(()->{replace("blue",0xffffff00);give();});}
                case 3 -> mc.reloadResourcePacks();
                case 4 -> {automaticReloads=ClientPublishedItemAssets.reloads();server(ExternalItemAssetSmoke::give);}
                case 5 -> {NeoForgeClientResourceManager.getInstance().resetSession();server(()->com.reality.neoforge.server.resource.NeoForgeServerResourceManager.getInstance().onPlayerJoin(player()));}
                case 6 -> {previousRef=view.visualAsset();ClientItemBlueprintCache.clear();NeoForgeClientResourceManager.getInstance().resetSession();}
            }
        }else if(phase==6&&ClientPublishedItemAssets.idle()){
            check(ClientPublishedItemAssets.model(previousRef)==null,"removed/session-old texture still visible");
            phase=7;RealityMod.LOGGER.info("EXTERNAL_ITEM_ASSETS_CLIENT_PASS actual publisher, immutable world files, manifest/chunks/cache, native generated models, held/ground, numeric switch without reload, hot edit one reload, F3T, repeated publication, cache-hit and removal");
            mc.level.disconnect();mc.disconnect(new TitleScreen());mc.stop();
        }
        if(mc.screen!=null&&mc.getOverlay()==null)mc.setScreen(null);
    }
    @SubscribeEvent public static void draw(RenderGuiEvent.Post event){
        if(!enabled()||!capture)return;var mc=Minecraft.getInstance();if(mc.player==null||mc.getOverlay()!=null)return;
        try{
            var graphics=event.getGuiGraphics();graphics.fill(10,10,340,105,0xff202020);
            graphics.drawString(mc.font,"PNG native model / scene "+phase,18,16,0xffffff);
            var stack=mc.player.getMainHandItem();
            for(int i=0;i<3;i++){
                var context=switch(i){case 0->ItemDisplayContext.GUI;case 1->ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;default->ItemDisplayContext.GROUND;};
                if(i==0){
                    graphics.pose().pushPose();graphics.pose().translate(29,40,0);graphics.pose().scale(3.25f,3.25f,3.25f);
                    graphics.renderItem(stack,0,0);graphics.pose().popPose();
                    graphics.drawString(mc.font,"GUI",25,90,0xffffff);continue;
                }
                graphics.pose().pushPose();graphics.pose().translate(55+i*105,66,150);graphics.pose().scale(52,-52,52);
                mc.getItemRenderer().renderStatic(stack,context,15728880,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,graphics.pose(),graphics.bufferSource(),mc.level,0);
                graphics.pose().popPose();graphics.drawString(mc.font,context.name().replace("FIRST_PERSON_RIGHT_HAND","HAND"),25+i*105,90,0xffffff);
            }
            graphics.flush();
            try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
                String variant=Boolean.getBoolean("reality.externalAssetShaderQA")?"shader":net.neoforged.fml.ModList.get().isLoaded("sodium")?"sodium":"native";
                var file=mc.gameDirectory.toPath().resolve("screenshots/item-assets-"+phase+"-"+variant+".png");java.nio.file.Files.createDirectories(file.getParent());image.writeToFile(file);
                int red=0,blue=0,green=0,yellow=0;
                for(int y=25;y<Math.min(image.getHeight(),315);y++)for(int x=20;x<Math.min(image.getWidth(),1030);x++){
                    int c=image.getPixelRGBA(x,y),r=c&255,g=(c>>>8)&255,b=(c>>>16)&255;
                    if(r>180&&g<80&&b<80)red++;if(b>180&&r<80&&g<80)blue++;if(g>150&&r<100&&b<100)green++;if(r>170&&g>170&&b<90)yellow++;
                }
                check(green>8,"green ground texture absent from framebuffer");
                check((phase==0?red:phase==1?blue:yellow)>8,"active held texture color absent from framebuffer");
                RealityMod.LOGGER.info("EXTERNAL_ITEM_ASSET_FRAME_PASS phase={} red={} blue={} green={} yellow={} file={}",phase,red,blue,green,yellow,file);
            }
            capture=false;drawn=true;
        }catch(Throwable error){failure=error;}
    }
    private static net.minecraft.server.level.ServerPlayer player(){return Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");}
    private static void server(Runnable action){serverDone=false;Minecraft.getInstance().getSingleplayerServer().execute(()->{try{action.run();serverDone=true;}catch(Throwable error){failure=error;}});}
    private static void set(double value){RealityMod.getInstance().getHolderBridge().ofLevel(player().level()).set(com.reality.core.id.VariableId.parse("assetqa:stage"),value);}
    private static void give(){ExternalContentDelivery.give(player(),document,"assetqa-held");}
    private static void replace(String id,int rgba){for(var value:document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("assets")){var a=value.getAsJsonObject();if(a.get("id").getAsString().equals(id))a.addProperty("data",png(rgba));}}
    private static String png(int rgba){try{
        var image=new java.awt.image.BufferedImage(16,16,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for(int y=2;y<14;y++)for(int x=2;x<14;x++)image.setRGB(x,y,rgba);
        var out=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"PNG",out);image.flush();return "data:image/png;base64,"+Base64.getEncoder().encodeToString(out.toByteArray());
    }catch(Exception error){throw new IllegalStateException(error);}}
    private static JsonObject document(){
        var doc=JsonParser.parseString("""
        {"privateContent":{"studio":{"variables":[{"id":"assetqa:stage","name":"素材阶段","domain":"world","initial":0}],"assets":[],"canvas":{"boards":[
        {"id":"assetqa-held","ownerId":"assetqa","form":"held","name":"自定义贴图自动测试","nodes":[
        {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:trident","textureAsset":"red"}},
        {"id":"check","type":"check","priority":1,"mode":"all","conditions":[{"source":"world","ref":"assetqa:stage","op":">=","right":"number","value":1}]},
        {"id":"next","type":"object","kind":"item","props":{"appearance":"minecraft:apple","textureAsset":"blue"}}],
        "edges":[{"from":"root","to":"check","port":"next"},{"from":"check","to":"next","port":"yes"}]},
        {"id":"assetqa-ground","ownerId":"assetqa","form":"ground","name":"地面贴图","nodes":[
        {"id":"ground","type":"object","kind":"item","props":{"appearance":"minecraft:stick","textureAsset":"green"}}],"edges":[]}
        ]}}}}
        """).getAsJsonObject();
        var list=doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("assets");
        for(var entry:Map.of("red",0xffff0000,"blue",0xff0000ff,"green",0xff00ff00).entrySet()){
            var asset=new JsonObject();asset.addProperty("id",entry.getKey());asset.addProperty("name",entry.getKey()+".png");asset.addProperty("kind","texture");asset.addProperty("data",png(entry.getValue()));list.add(asset);
        }return doc;
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}

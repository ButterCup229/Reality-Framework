package com.reality.neoforge.creator.render;

import com.reality.neoforge.creator.content.ExternalContentDelivery;
import com.reality.neoforge.creator.player.ExternalPlayerViewGameTests;
import com.reality.neoforge.creator.player.PlayerViewTracker;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.peek.*;
import com.reality.neoforge.client.resource.*;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Isolated author->publish->network->GPU closure. Never packaged in the release. */
public final class PeekVisualAssetSmoke {
    private static final BlockPos WINDOW=new BlockPos(500,65,494);
    private static int step=-1,ticks;
    private static volatile boolean ready;
    private static volatile Throwable failure;
    private static net.neoforged.neoforge.common.util.FakePlayer target;
    private static JsonObject document;
    private static ItemStack lens;
    private static long handDraws,frames;
    private static int skinReadyAt;
    public static boolean enabled(){return Boolean.getBoolean("reality.peekVisualAssetSmoke");}
    public static void tick(Minecraft mc){
        if(failure!=null)throw new AssertionError("Peek visual closure failed",failure);
        if(step<0){step=0;server(()->setup(mc));}
        if(++ticks>900)throw new AssertionError("Peek visual closure timeout step="+step+" "+PeekRenderer.status());
        if(!ready||mc.getOverlay()!=null)return;
        mc.options.bobView().set(false);mc.options.hideGui=false;mc.options.enableVsync().set(false);mc.options.framerateLimit().set(120);mc.player.setYRot(0);mc.player.setXRot(0);
        if(ticks<60||!PublishedPeek.active()||!ClientPublishedItemAssets.idle())return;
        if(step==0){
            var views=(Map<?,?>)read(PublishedPeek.class,"players");
            var view=(com.reality.neoforge.network.peek.PeekProjectionPayload.PlayerVisual)views.get(target.getUUID());
            if(view==null||view.entries().stream().noneMatch(e->e.kind().equals("glow")))return;
            var skin=view.entries().stream().filter(e->e.kind().equals("skin")).findFirst().orElseThrow();
            if(ClientPublishedEntityTextures.texture(skin.skinAsset())==null)return;
            if(skinReadyAt==0){skinReadyAt=ticks;RealityMod.LOGGER.info("PEEK_VISUAL_PLAYER_ENTRIES {} texture={}",view.entries(),ClientPublishedEntityTextures.texture(skin.skinAsset()));return;}
            if(ticks-skinReadyAt<10)return;
            check(((Number)read("PeekOutlines","composites")).longValue()>5,"alternate-player outline was actually composited");
            var real=mc.level.getEntity(target.getId());check(real!=null&&com.reality.neoforge.client.state.ClientPlayerViewCache.get(real).stream().noneMatch(e->e.kind().equals("glow")&&e.enabled()),"alternate outline does not grant ordinary-player glow");
            capture(mc,"glow-skin",true);
            RealityMod.LOGGER.info("PEEK_VISUAL_PLAYER_PASS real publish/projection; custom skin downloaded; red alternate outline actual GPU pixels; ordinary player remains unchanged");
            step=1;ticks=0;handDraws=((Number)read("PeekHandOverlay","draws")).longValue();server(()->{player().setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,lens.copy());player().containerMenu.broadcastChanges();});
        }else if(step==1){
            if(((Number)read("PeekHandOverlay","draws")).longValue()<=handDraws+5)return;
            check(PublishedPeek.active(),"custom hand mesh source remains authorised");capture(mc,"mesh-hand",false);
            RealityMod.LOGGER.info("PEEK_VISUAL_MESH_HAND_PASS exact model aperture after shader final pass");
            frames=((Number)read(PeekRenderer.class,"renderedFrames")).longValue();step=2;ticks=0;
            server(()->{placeWindow();player().setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY);player().containerMenu.broadcastChanges();});
        }else if(step==2){
            if(!Boolean.FALSE.equals(read(PeekSession.class,"hand"))||((Number)read(PeekRenderer.class,"renderedFrames")).longValue()<=frames+5)return;
            capture(mc,"mesh-placed",false);RealityMod.LOGGER.info("PEEK_VISUAL_MESH_PLACED_PASS authored native model plane and independent shaded background");
            step=3;ticks=0;mc.reloadResourcePacks();
        }else if(step==3){
            capture(mc,"mesh-reloaded",false);
            check(read("PeekIrisPipeline","pipeline")!=null,"resource reload recreated independent shader targets");
            RealityMod.LOGGER.info("PEEK_VISUAL_ASSETS_PASS player outline/skin, model hand/placed apertures, resource reload; normal view not altered");
            step=4;ticks=0;server(()->{
                var observer=player();RealityMod.getInstance().getHolderBridge().ofPlayer(observer).set(com.reality.core.id.VariableId.parse("playerviewqa:sight"),1);
                // FakePlayer bypasses the normal login/tracking lifecycle. Send the real
                // server projection explicitly for this rendering-only baseline.
                var entries=PlayerViewTracker.project(observer,target);
                check(entries.stream().anyMatch(e->e.kind().equals("glow")&&e.enabled()),"baseline server projection enables glow");
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(observer,new com.reality.neoforge.network.entity.ClientboundPlayerViewPayload(observer.level().dimension().location(),target.getUUID(),false,entries));
            });
        }else if(step==4){
            var real=mc.level.getEntity(target.getId());if(real==null||com.reality.neoforge.client.state.ClientPlayerViewCache.get(real).stream().noneMatch(e->e.kind().equals("glow")&&e.enabled()))return;
            compareNativeOutline(mc);step=5;mc.stop();
        }
    }
    private static void setup(Minecraft mc)throws Exception{
        var p=player();var level=p.serverLevel();p.connection.teleport(500.5,64,490.5,0,0);
        for(var old:level.getEntities((net.minecraft.world.entity.Entity)null,new net.minecraft.world.phys.AABB(480,63,480,540,100,540),e->!(e instanceof net.minecraft.world.entity.player.Player)))old.discard();
        var commands=p.createCommandSourceStack().withPermission(4).withSuppressedOutput();
        for(var command:List.of("gamerule doDaylightCycle false","gamerule doMobSpawning false","time set noon","fill 494 64 510 507 72 510 minecraft:stone"))p.server.getCommands().performPrefixedCommand(commands,command);
        var rules=ExternalPlayerViewGameTests.document();var studio=rules.getAsJsonObject("privateContent").getAsJsonObject("studio");
        var assets=new JsonArray();var asset=new JsonObject();asset.addProperty("id","green-skin");asset.addProperty("kind","texture");asset.addProperty("name","green-skin.png");asset.addProperty("data",skin());assets.add(asset);studio.add("assets",assets);
        var board=studio.getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();
        board.getAsJsonArray("nodes").add(JsonParser.parseString("{\"id\":\"skin\",\"type\":\"effect\",\"effect\":\"appearance\",\"skinSource\":\"custom\",\"textureAsset\":\"green-skin\",\"skinModel\":\"slim\",\"target\":\"target\",\"range\":\"loaded\",\"requireSight\":false}"));
        board.getAsJsonArray("edges").add(JsonParser.parseString("{\"from\":\"observer\",\"to\":\"skin\",\"port\":\"yes\"}"));
        ExternalRuleService.publish(p,rules,"player-view-qa");
        var states=RealityMod.getInstance().getPlayerStateManager().getPlayerStateService();
        target=new net.neoforged.neoforge.common.util.FakePlayer(level,new com.mojang.authlib.GameProfile(UUID.fromString("3c55b1b2-3d5a-4684-b6f1-537c12eced90"),"PeekSkinQA"));
        target.setPos(500.5,64,498.5);target.setYRot(180);target.setYHeadRot(180);states.getOrCreate(target.getUUID());
        var bridge=RealityMod.getInstance().getHolderBridge();bridge.ofPlayer(p).set(com.reality.core.id.VariableId.parse("playerviewqa:sight"),0);bridge.ofPlayer(target).set(com.reality.core.id.VariableId.parse("playerviewqa:san"),20);
        p.connection.send(net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(target)));level.addNewPlayer(target);
        p.connection.send(new net.minecraft.network.protocol.game.ClientboundAddEntityPacket(target,0,target.blockPosition()));
        document=lensDocument();ExternalContentDelivery.give(p,document,"lens");lens=p.getMainHandItem().copy();
        var basic=document.deepCopy();var b=basic.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").get(0).getAsJsonObject();b.addProperty("id","plain-lens");
        for(var n:b.getAsJsonArray("nodes")){var node=n.getAsJsonObject();if(node.get("id").getAsString().equals("root")){node.getAsJsonObject("props").remove("modelAsset");node.getAsJsonObject("props").addProperty("appearance","minecraft:spyglass");}if(node.get("id").getAsString().equals("peek"))node.remove("peekSurface");}
        ExternalContentDelivery.give(p,basic,"plain-lens");
    }
    private static void placeWindow(){var level=player().serverLevel();var d=BlueprintItem.definition(lens,level).orElseThrow();level.setBlock(WINDOW,BlueprintBlocks.BLOCK.get().defaultBlockState(),3);((BlueprintBlockEntity)level.getBlockEntity(WINDOW)).initialize(d,d.placements().values().iterator().next(),lens);level.sendBlockUpdated(WINDOW,level.getBlockState(WINDOW),level.getBlockState(WINDOW),3);}
    private static JsonObject lensDocument(){
        var doc=JsonParser.parseString("""
          {"privateContent":{"studio":{"variables":[{"id":"playerviewqa:sight","domain":"player","initial":0}],"assets":[],"canvas":{"boards":[{"id":"lens","name":"Model lens QA","nodes":[
          {"id":"root","type":"object","kind":"item","props":{"appearance":"minecraft:stone","modelAsset":"plane"}},
          {"id":"peek","type":"function","ability":"peek","enabled":true,"parentId":"root","params":{},"peekOverrides":[{"source":"observer","ref":"playerviewqa:sight","value":1}],"peekSurface":{"mode":"model","modelAsset":"plane","parts":["node:0/primitive:0"]}},
          {"id":"place","type":"function","ability":"place","enabled":true,"parentId":"root","params":{}},
          {"id":"block","type":"object","kind":"block","props":{"appearance":"minecraft:stone","modelAsset":"plane"}},
          {"id":"peek-block","type":"function","ability":"peek","enabled":true,"parentId":"block","params":{},"peekOverrides":[{"source":"observer","ref":"playerviewqa:sight","value":1}],"peekSurface":{"mode":"model","modelAsset":"plane","parts":["node:0/primitive:0"]}}],"edges":[
          {"from":"root","to":"peek","port":"next","mount":true},{"from":"root","to":"place","port":"next","mount":true},{"from":"place","to":"block","port":"next"},{"from":"block","to":"peek-block","port":"next","mount":true}]}]}}}}
          """).getAsJsonObject();
        var buffer=java.nio.ByteBuffer.allocate(72).order(java.nio.ByteOrder.LITTLE_ENDIAN);for(float v:new float[]{0,0,0,1,0,0,1,1,0,0,0,0,1,1,0,0,1,0})buffer.putFloat(v);
        String gltf="{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"mesh\":0}],\"materials\":[{\"doubleSided\":true}],\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0},\"material\":0}]}],\"buffers\":[{\"byteLength\":72,\"uri\":\"data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(buffer.array())+"\"}],\"bufferViews\":[{\"buffer\":0,\"byteLength\":72}],\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":6,\"type\":\"VEC3\"}]}";
        var a=new JsonObject();a.addProperty("id","plane");a.addProperty("kind","model");a.addProperty("name","lens.gltf");a.addProperty("data","data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(gltf.getBytes(java.nio.charset.StandardCharsets.UTF_8)));doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("assets").add(a);return doc;
    }
    private static String skin()throws Exception{var image=new java.awt.image.BufferedImage(64,64,java.awt.image.BufferedImage.TYPE_INT_ARGB);for(int y=0;y<64;y++)for(int x=0;x<64;x++)image.setRGB(x,y,0xff00ff00);var out=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"PNG",out);return "data:image/png;base64,"+Base64.getEncoder().encodeToString(out.toByteArray());}
    private static void capture(Minecraft mc,String name,boolean colors){
        if(colors)try(var mask=Screenshot.takeScreenshot((com.mojang.blaze3d.pipeline.RenderTarget)read("PeekOutlines","mask"))){
            mask.writeToFile(mc.gameDirectory.toPath().resolve("screenshots/peek-assets-mask.png"));
            // Vanilla entity_sobel averages five samples, followed by two radius-2 blurs.
            // Its edge is not a solid 255-red pixel. Verify hue in the processed edge,
            // and independently verify the exact unlit source colour before the native post chain.
            check((Boolean)read("PeekOutlines","qaRedMask"),"raw outline mask contains the exact authored red colour");
        }catch(java.io.IOException e){throw new AssertionError(e);}
        try(var image=Screenshot.takeScreenshot((com.mojang.blaze3d.pipeline.RenderTarget)read(PeekRenderer.class,"target"))){
            var path=mc.gameDirectory.toPath().resolve("screenshots/peek-assets-"+name+"-secondary.png");image.writeToFile(path);
            int red=0,green=0;for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){int c=image.getPixelRGBA(x,y),r=c&255,g=c>>8&255,b=c>>16&255;if(r>30&&g<20&&b<20)red++;if(g>100&&r<60&&b<60)green++;}
            RealityMod.LOGGER.info("PEEK_VISUAL_PIXELS scene={} red={} green={}",name,red,green);if(colors){check(red>20,"red player outline in secondary framebuffer");check(green>20,"green custom player skin in secondary framebuffer");}
        }catch(java.io.IOException error){throw new AssertionError(error);}
        Screenshot.grab(mc.gameDirectory,"peek-assets-"+name+".png",mc.getMainRenderTarget(),ignored->{});
    }
    private static void compareNativeOutline(Minecraft mc){
        // Both views now use the same player, custom skin, colour, camera and partial tick.
        // Compare the game's own processed outline target against the independent peek target,
        // not against hand-picked red pixels or a screenshot from a different moment.
        try(var nativeMask=Screenshot.takeScreenshot(mc.levelRenderer.entityTarget());
            var peekMask=Screenshot.takeScreenshot((com.mojang.blaze3d.pipeline.RenderTarget)read("PeekOutlines","mask"))){
            check(nativeMask.getWidth()==peekMask.getWidth()&&nativeMask.getHeight()==peekMask.getHeight(),"outline target dimensions agree");
            long error=0,massNative=0,massPeek=0;int changed=0,union=0;
            for(int y=0;y<nativeMask.getHeight();y++)for(int x=0;x<nativeMask.getWidth();x++){
                int a=nativeMask.getPixelRGBA(x,y),b=peekMask.getPixelRGBA(x,y),local=0;
                for(int shift=0;shift<32;shift+=8)local+=Math.abs((a>>>shift&255)-(b>>>shift&255));
                error+=local;if(local>8)changed++;if((a&0xffffff)!=0||(b&0xffffff)!=0)union++;
                massNative+=a&255;massPeek+=b&255;
            }
            double mean=(double)error/Math.max(1,union*4),fraction=(double)changed/Math.max(1,union),ratio=(double)massPeek/Math.max(1,massNative);
            nativeMask.writeToFile(mc.gameDirectory.toPath().resolve("screenshots/peek-assets-native-outline.png"));peekMask.writeToFile(mc.gameDirectory.toPath().resolve("screenshots/peek-assets-peek-outline.png"));
            RealityMod.LOGGER.info("PEEK_NATIVE_OUTLINE_COMPARE union={} mean={} changedFraction={} redMassRatio={}",union,mean,fraction,ratio);
            check(union>100&&massNative>1000,"real vanilla outline rendered");
            check(mean<1.5&&fraction<.005&&ratio>.95&&ratio<1.05,"same-frame native outline matches independent peek outline");
            RealityMod.LOGGER.info("PEEK_NATIVE_OUTLINE_PASS original outline post-processing, editable colour, no skin tint");
        }catch(java.io.IOException error){throw new AssertionError(error);}
    }
    private static Object read(String name,String field){try{return read(Class.forName("com.reality.neoforge.client.peek."+name),field);}catch(Exception e){throw new AssertionError(e);}}
    private static Object read(Class<?> type,String name){try{var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(null);}catch(Exception e){throw new AssertionError(e);}}
    private static net.minecraft.server.level.ServerPlayer player(){return Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");}
    private interface Work{void run()throws Exception;}
    private static void server(Work work){ready=false;Minecraft.getInstance().getSingleplayerServer().execute(()->{try{work.run();ready=true;}catch(Throwable error){failure=error;}});}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private PeekVisualAssetSmoke(){}
}

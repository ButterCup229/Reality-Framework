package com.reality.neoforge.creator.content;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.resource.*;
import com.reality.neoforge.client.render.item.ClientBlueprintView;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Actual author-document publication -> transfer -> animated GPU model in isolated CanvasQA. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class ExternalModelAssetSmoke {
    private static int step=-1,ticks;
    private static volatile boolean prepared;
    private static volatile Throwable failure;
    private static int[] firstPose;
    private static long reloads,settlingReloads=-1;
    private static int settledAt;
    private static boolean poseAdvanced;
    private static boolean capture,drawn;
    private static com.reality.core.creator.appearance.VisualAssetReference reference;
    private static UUID mobId;
    public static boolean enabled(){return Boolean.getBoolean("reality.externalModelAssetSmoke");}
    public static void tick(Minecraft mc){
        if(failure!=null)throw new AssertionError("Model closure failed",failure);
        if(step<0){step=0;mc.getSingleplayerServer().execute(()->{try{setup(mc);prepared=true;}catch(Throwable error){failure=error;}});}
        if(++ticks>700)throw new AssertionError("Model closure timeout step="+step);
        if(!prepared||mc.getOverlay()!=null)return;
        mc.options.hideGui=false;mc.options.bobView().set(false);mc.player.setYRot(0);mc.player.setXRot(10);
        var view=ClientBlueprintView.resolve(mc.player.getMainHandItem()).orElse(null);
        if(view==null||!(ClientPublishedItemAssets.model(view.visualAsset()) instanceof PublishedMeshBakedModel mesh)||!ClientPublishedItemAssets.idle())return;
        check(mesh.animated(),"published animation bakes all frames");
        var pose=mesh.getQuads(null,null,net.minecraft.util.RandomSource.create()).getFirst().getVertices();
        if(step==0){
            // Item, block and entity manifests arrive separately on a cold/native start.
            // Measure animation only after a quiet resource window, not during that transfer.
            long current=ClientPublishedItemAssets.reloads();if(current!=settlingReloads){settlingReloads=current;settledAt=ticks;return;}if(ticks-settledAt<20)return;
            var q=mesh.getQuads(null,null,net.minecraft.util.RandomSource.create()).getFirst();
            RealityMod.LOGGER.info("EXTERNAL_MODEL_DATA color={} spritePixel={} sprite={} uv={},{} renderer={}",Integer.toHexString(q.getVertices()[3]),Integer.toHexString(q.getSprite().getPixelRGBA(0,0,0)),q.getSprite().contents().name(),Float.intBitsToFloat(q.getVertices()[4]),Float.intBitsToFloat(q.getVertices()[5]),mc.getItemRenderer().getModel(mc.player.getMainHandItem(),mc.level,mc.player,0).getClass().getName());
            firstPose=pose.clone();reference=view.visualAsset();reloads=ClientPublishedItemAssets.reloads();step=1;ticks=0;
        }
        else if(step==1){
            poseAdvanced|=!Arrays.equals(firstPose,pose);if(ticks<25)return;
            check(poseAdvanced,"actual rendered model changes pose without resource reload");
            check(ClientPublishedItemAssets.reloads()==reloads,"animation does not reload resources per frame");
            var block=com.reality.neoforge.client.render.block.ClientBlueprintBlocks.visual(new BlockPos(499,65,495));
            check(block!=null,"published animated block is tracked");
            var target=mc.level.entitiesForRendering();boolean found=false;
            for(var entity:target)if(entity.getUUID().equals(mobId)){var visual=com.reality.neoforge.client.state.ClientEntityProjectionCache.get(entity);found=visual!=null&&ClientPublishedItemAssets.model(visual.visualAsset()) instanceof PublishedMeshBakedModel;}
            if(!found)return;
            capture=true;step=2;
        }else if(step==2&&drawn){drawn=false;mc.reloadResourcePacks();step=3;ticks=0;}
        else if(step==3&&ticks>=30){
            check(reference.equals(view.visualAsset()),"F3T keeps immutable resource identity");capture=true;step=4;
        }else if(step==4&&drawn){
            RealityMod.LOGGER.info("EXTERNAL_MODELS_GPU_PASS author JSON, model publication, resource transfer, native item/block/entity paths, animation poses, no per-frame reload, F3T and actual pixels");
            mc.stop();step=5;
        }
    }
    private static void setup(Minecraft mc){
        var p=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");var doc=document();
        ExternalContentDelivery.give(p,doc,"mesh-item");var held=p.getMainHandItem().copy();
        ExternalContentDelivery.give(p,doc,"mesh-block");var stack=p.getMainHandItem();var definition=BlueprintItem.definition(stack,p.level()).orElseThrow();var pos=new BlockPos(499,65,495);
        p.level().setBlock(pos,BlueprintBlocks.BLOCK.get().defaultBlockState(),3);((BlueprintBlockEntity)p.level().getBlockEntity(pos)).initialize(definition,definition.placements().values().iterator().next(),stack);p.level().sendBlockUpdated(pos,p.level().getBlockState(pos),p.level().getBlockState(pos),3);
        var product=ExternalContentDelivery.publish(p,doc,"mesh-entity");
        var entity=net.minecraft.world.entity.EntityType.PIG.create(p.level());entity.setPos(502,64,495);entity.setNoAi(true);entity.setNoGravity(true);
        entity.getPersistentData().putUUID(com.reality.neoforge.entity.BlueprintEntityRuntime.ID,UUID.fromString(product.get("id").getAsString()));
        p.serverLevel().addFreshEntity(entity);mobId=entity.getUUID();p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,held);p.containerMenu.broadcastChanges();
    }
    @SubscribeEvent public static void draw(RenderGuiEvent.Post event){
        if(!enabled()||!capture)return;var mc=Minecraft.getInstance();if(mc.getOverlay()!=null)return;
        try{
            var gui=event.getGuiGraphics();gui.fill(10,10,150,140,0xff202020);gui.pose().pushPose();gui.pose().translate(35,35,0);gui.pose().scale(6,6,6);gui.renderItem(mc.player.getMainHandItem(),0,0);gui.pose().popPose();gui.flush();
            try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
                int red=0;for(int y=30;y<Math.min(image.getHeight(),420);y++)for(int x=25;x<Math.min(image.getWidth(),450);x++){int c=image.getPixelRGBA(x,y);if((c&255)>120&&(c>>8&255)<70&&(c>>16&255)<70)red++;}
                var output=mc.gameDirectory.toPath().resolve("screenshots/model-assets-"+step+".png");java.nio.file.Files.createDirectories(output.getParent());image.writeToFile(output);
                RealityMod.LOGGER.info("EXTERNAL_MODEL_FRAME_SAMPLE step={} redPixels={} file={}",step,red,output);
                check(red>100,"custom model's red material is visible in actual GPU framebuffer");
            }
            capture=false;drawn=true;
        }catch(Throwable error){failure=error;}
    }
    static JsonObject document(){
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"assets\":[],\"canvas\":{\"boards\":[]}}}}").getAsJsonObject();var studio=doc.getAsJsonObject("privateContent").getAsJsonObject("studio");
        var mesh=new JsonObject();mesh.addProperty("id","red-mesh");mesh.addProperty("kind","model");mesh.addProperty("name","animated-red.gltf");mesh.addProperty("data","data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(gltf().getBytes(StandardCharsets.UTF_8)));studio.getAsJsonArray("assets").add(mesh);
        for(var kind:List.of("item","block","entity"))studio.getAsJsonObject("canvas").getAsJsonArray("boards").add(JsonParser.parseString("{\"id\":\"mesh-"+kind+"\",\"name\":\"Animated mesh "+kind+"\",\"nodes\":[{\"id\":\"root\",\"type\":\"object\",\"kind\":\""+kind+"\",\"props\":{\"appearance\":\"minecraft:"+(kind.equals("entity")?"pig":"stone")+"\",\"modelAsset\":\"red-mesh\"}}],\"edges\":[]}"));
        return doc;
    }
    private static String gltf(){
        float[] points={0,0,0,1,0,0,1,1,0, 0,0,0,1,1,0,0,1,0, 0,0,1,1,1,1,1,0,1, 0,0,1,0,1,1,1,1,1, 0,0,0,0,1,0,0,1,1, 0,0,0,0,1,1,0,0,1, 1,0,0,1,1,1,1,1,0, 1,0,0,1,0,1,1,1,1, 0,1,0,1,1,0,1,1,1, 0,1,0,1,1,1,0,1,1, 0,0,0,1,0,1,1,0,0, 0,0,0,0,0,1,1,0,1};
        var data=ByteBuffer.allocate(points.length*4+32).order(ByteOrder.LITTLE_ENDIAN);for(float v:points)data.putFloat(v);data.putFloat(0).putFloat(1);for(float v:new float[]{0,0,0,.25f,0,0})data.putFloat(v);
        return """
          {"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],
           "materials":[{"doubleSided":true,"pbrMetallicRoughness":{"baseColorFactor":[1,0,0,1],"metallicFactor":0,"roughnessFactor":1}}],
           "meshes":[{"primitives":[{"attributes":{"POSITION":0},"material":0}]}],
           "buffers":[{"byteLength":%d,"uri":"data:application/octet-stream;base64,%s"}],
           "bufferViews":[{"buffer":0,"byteLength":432},{"buffer":0,"byteOffset":432,"byteLength":8},{"buffer":0,"byteOffset":440,"byteLength":24}],
           "accessors":[{"bufferView":0,"componentType":5126,"count":36,"type":"VEC3"},{"bufferView":1,"componentType":5126,"count":2,"type":"SCALAR"},{"bufferView":2,"componentType":5126,"count":2,"type":"VEC3"}],
           "animations":[{"samplers":[{"input":1,"output":2}],"channels":[{"sampler":0,"target":{"node":0,"path":"translation"}}]}]}
          """.formatted(data.capacity(),Base64.getEncoder().encodeToString(data.array()));
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}

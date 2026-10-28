package com.reality.neoforge.creator.content;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import java.util.*;

/** Optional, isolated QA. Compares real and projected blocks at the SAME camera coordinates
 * with a real shader pipeline. No production compile/runtime Iris dependency. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class ExternalShaderSmoke {
    private static final String[] MATERIALS={"dirt","stone","grass_block","oak_leaves","glass","red_stained_glass","glowstone"};
    private record Scene(String material,String route,long time){String label(){return route+"-"+material+"-"+time;}}
    private static List<Scene> scenes(){
        if(Boolean.getBoolean("reality.externalRenderReload"))return List.of(new Scene("glass",Boolean.getBoolean("reality.externalLegacyRenderSmoke")?"position":"authored",6000));
        if(!Boolean.getBoolean("reality.externalLegacyRenderSmoke")){
            var requested=System.getProperty("reality.externalRenderMaterials");
            var materials=requested==null?Arrays.asList(MATERIALS):Arrays.asList(requested.split(","));
            if(materials.isEmpty()||!Arrays.asList(MATERIALS).containsAll(materials))throw new IllegalArgumentException("Unknown render QA material filter");
            return materials.stream().map(m->new Scene(m,"authored",6000)).toList();
        }
        var all=List.of(new Scene("glass","type",6000),new Scene("glowstone","type",18000),new Scene("oak_fence","type",6000),
                new Scene("glass","position",6000),new Scene("glowstone","position",18000),new Scene("oak_stairs","position",6000));
        return all.subList(Integer.getInteger("reality.externalRenderStart",0),all.size());
    }
    private static final List<Double> FRAMES=new ArrayList<>();
    private static long lastFrame;
    private static volatile Throwable failure;
    private static volatile boolean changing;
    private static String measurement="";
    private static int[][] referencePixels;
    private static net.minecraft.world.phys.Vec3 referencePosition;
    private static final String[] AREAS={"side","top","ground-shadow"};
    public static boolean enabled(){return Boolean.getBoolean("reality.externalShaderSmoke")||Boolean.getBoolean("reality.externalBlockRenderSmoke");}
    public static void requireShaders(){
        if(!Boolean.getBoolean("reality.externalShaderSmoke")){
            try{var api=Class.forName("net.irisshaders.iris.api.v0.IrisApi");check(!Boolean.TRUE.equals(api.getMethod("isShaderPackInUse").invoke(api.getMethod("getInstance").invoke(null))),"plain reference accidentally has shaders enabled");}
            catch(ClassNotFoundException expected){}catch(ReflectiveOperationException e){throw new AssertionError(e);}return;
        }
        try{
            var api=Class.forName("net.irisshaders.iris.api.v0.IrisApi");var instance=api.getMethod("getInstance").invoke(null);
            check(Boolean.TRUE.equals(api.getMethod("isShaderPackInUse").invoke(instance)),"Iris is installed but no shaderpack is active");
            check(!Boolean.TRUE.equals(Class.forName("net.irisshaders.iris.Iris").getMethod("isFallback").invoke(null)),"shader pipeline fell back");
        }catch(ReflectiveOperationException e){throw new AssertionError("Active Iris shaderpack required",e);}
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Post e){
        if(!enabled()||measurement.isEmpty())return;
        long now=System.nanoTime();if(lastFrame!=0)FRAMES.add((now-lastFrame)/1_000_000d);lastFrame=now;
    }
    public static void tick(int tick){
        var mc=Minecraft.getInstance();if(failure!=null)throw new AssertionError("Shader scene setup failed",failure);
        boolean reload=Boolean.getBoolean("reality.externalRenderReload");int period=reload?600:300;
        int material=tick/period,phase=tick%period;
        var scenarios=scenes();if(material>=scenarios.size()){RealityMod.LOGGER.info("EXTERNAL_SHADER_SMOKE_PASS {} native/projected material comparisons, legacy={}",scenarios.size(),Boolean.getBoolean("reality.externalLegacyRenderSmoke"));mc.stop();return;}
        var scenario=scenarios.get(material);String name=scenario.material(),label=scenario.label();
        if(phase==0){requireShaders();mc.options.hideGui=true;mc.options.enableVsync().set(false);mc.options.framerateLimit().set(260);scene(scenario,false);}
        if(phase==50){check(!changing,"native scene completed");begin("native:"+name);}
        if(phase==100){finish();referencePosition=mc.player.position();referencePixels=new int[][]{pixels(0),pixels(1),pixels(2)};shot("native-"+label);scene(scenario,true);}
        if(phase==160){check(!changing,"projected scene completed");begin("projected:"+name);}
        if(phase==210||reload&&phase==500){
            check(mc.player.position().distanceToSqr(referencePosition)<1e-8,"QA_SAMPLE_INVALID: camera position differs from native reference");
            finish();requireShaders();shot("projected-"+label+(phase==500?"-reloaded":""));
            if(phase==500)RealityMod.LOGGER.info("EXTERNAL_RENDER_RELOAD_SAMPLE {}",label);
            for(int area=0;area<AREAS.length;area++){
            int[] actualPixels=pixels(area),expectedPixels=referencePixels[area];double[] actual=sample(actualPixels),reference=sample(expectedPixels);
            double meanError=0;int large=0;for(int i=0;i<actualPixels.length;i++){
                int a=actualPixels[i],b=expectedPixels[i];double error=(Math.abs((a&255)-(b&255))+Math.abs((a>>8&255)-(b>>8&255))+Math.abs((a>>16&255)-(b>>16&255)))/3d;
                meanError+=error;if(error>40)large++;
            }
            meanError/=actualPixels.length;double changed=(double)large/actualPixels.length;
            RealityMod.LOGGER.info("EXTERNAL_SHADER_COMPARE {} {} nativeRGB={}, projectedRGB={}, meanPixelError={}, largeDifferenceFraction={}",label,AREAS[area],Arrays.toString(reference),Arrays.toString(actual),meanError,changed);
            // TAA, wind and temporal shadows are animated. Tolerance still rejects missing meshes,
            // carrier textures, wrong tint or wrong render layers over the sampled front face.
            check(meanError<15&&changed<.18,"native/projected mismatch for "+name+": error="+meanError+", large="+changed);
            double channelDrift=0;for(int c=0;c<3;c++)channelDrift=Math.max(channelDrift,Math.abs(actual[c]-reference[c]));
            check(channelDrift<(name.equals("oak_leaves")?5:3),"systematic brightness/tint drift for "+name+" "+AREAS[area]+": "+channelDrift);
            }
        }
        if(reload&&phase==240)teleport(new net.minecraft.world.phys.Vec3(2000,66,2000));
        if(reload&&phase==350){check(mc.level.getChunkSource().getChunk(31,31,false)==null,"original glass chunk actually unloaded");teleport(referencePosition);}
    }
    private static void teleport(net.minecraft.world.phys.Vec3 pos){var mc=Minecraft.getInstance();mc.getSingleplayerServer().execute(()->{
        var p=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");p.teleportTo(p.serverLevel(),pos.x,pos.y,pos.z,0,10);
    });}
    private static void begin(String name){measurement=name;FRAMES.clear();lastFrame=0;}
    private static void finish(){
        var level=Minecraft.getInstance().level;var pos=new BlockPos(500,64,500);
        RealityMod.LOGGER.info("EXTERNAL_RENDER_LIGHT {} {}, indexedGold={}, skyAtBlock={}, skyGround={}, skyTop={}, blockLight={}, sourceY={}",measurement,
                com.reality.neoforge.client.render.block.NativeVisualLighting.stats(),com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().getIndexedSectionCount(ResourceLocation.withDefaultNamespace("gold_block")),
                level.getBrightness(net.minecraft.world.level.LightLayer.SKY,pos),level.getBrightness(net.minecraft.world.level.LightLayer.SKY,pos.below()),level.getBrightness(net.minecraft.world.level.LightLayer.SKY,pos.above()),
                level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,pos),level.getChunkAt(pos).getSkyLightSources().getLowestSourceY(pos.getX()&15,pos.getZ()&15));
        var sorted=FRAMES.stream().sorted().toList();if(!sorted.isEmpty())RealityMod.LOGGER.info("EXTERNAL_SHADER_FRAMETIME {} frames={}, medianMs={}, p95Ms={}",measurement,sorted.size(),sorted.get(sorted.size()/2),sorted.get(Math.min(sorted.size()-1,(int)(sorted.size()*.95))));measurement="";
    }
    private static void scene(Scene scenario,boolean projected){
        String name=scenario.material();boolean legacy=!scenario.route().equals("authored");
        var mc=Minecraft.getInstance();changing=true;mc.getSingleplayerServer().execute(()->{try{
            var player=mc.getSingleplayerServer().getPlayerList().getPlayerByName("CanvasQA");var level=player.serverLevel();
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING).set(0,level.getServer());level.setDayTime(scenario.time());
            var visual=BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(name)).defaultBlockState();
            com.reality.core.creator.content.ItemBlueprint item=null;com.reality.core.creator.content.BlockBlueprint block=null;net.minecraft.world.item.ItemStack source=null;
            if(projected&&!legacy){
                var doc=com.google.gson.JsonParser.parseString("{\"privateContent\":{\"studio\":{\"canvas\":{\"boards\":[{\"id\":\"shader-"+name+"\",\"name\":\"Shader QA\",\"nodes\":[{\"id\":\"root\",\"type\":\"object\",\"kind\":\"block\",\"props\":{\"appearance\":\"minecraft:"+name+"\"}}],\"edges\":[]}]}}}}").getAsJsonObject();
                ExternalContentDelivery.give(player,doc,"shader-"+name);source=player.getMainHandItem();item=BlueprintItem.definition(source,level).orElseThrow();block=item.placements().values().iterator().next();
            }
            level.setBlock(new BlockPos(500,64,494),Blocks.AIR.defaultBlockState(),3);
            for(int x=0;x<32;x++)for(int z=0;z<32;z++){
                var pos=new BlockPos(496+x,64,496+z);level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
                level.setBlock(pos,projected?(legacy?Blocks.GOLD_BLOCK.defaultBlockState():BlueprintBlocks.BLOCK.get().defaultBlockState()):visual,3);
                if(projected&&!legacy){((BlueprintBlockEntity)level.getBlockEntity(pos)).initialize(item,block,source);level.sendBlockUpdated(pos,level.getBlockState(pos),level.getBlockState(pos),3);}
            }
            if(legacy){
                var rules=new ArrayList<com.reality.core.rule.model.RuleDefinition>();
                if(projected){
                    if(scenario.route().equals("type"))rules.add(legacyRule("type",com.reality.core.rule.model.TargetSelector.type(com.reality.core.rule.model.TargetKey.parse("minecraft:gold_block")),name));
                    else for(int x=0;x<32;x++)for(int z=0;z<32;z++)rules.add(legacyRule(x+"-"+z,com.reality.core.rule.model.TargetSelector.instance(com.reality.core.target.BlockTargetIdentity.of("minecraft","overworld",496+x,64,496+z).toInstanceKey()),name));
                }
                com.reality.neoforge.network.NeoForgeNetworkHandler.sendPublishedRules(player,new com.reality.core.rule.model.RuleSet(level.getGameTime(),System.currentTimeMillis(),"Isolated legacy render QA",rules));
            }
        }catch(Throwable e){failure=e;}finally{changing=false;}});
    }
    private static com.reality.core.rule.model.RuleDefinition legacyRule(String key,com.reality.core.rule.model.TargetSelector target,String visual){
        return new com.reality.core.rule.model.RuleDefinition(com.reality.core.rule.id.RuleId.parse("renderqa:"+key),"QA","",target,0,0,1,0,true,
                new com.reality.core.rule.condition.AndCondition(List.of()),Map.of("visual_block",com.reality.core.rule.model.RulePropertyValue.text("minecraft:"+visual)),List.of());
    }
    private static int[] pixels(int area){
        check(Minecraft.getInstance().screen==null&&Minecraft.getInstance().getOverlay()==null,"QA_SAMPLE_INVALID: menu/overlay covers the terrain, repeat the comparison without UI");
        try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            int x0=image.getWidth()/10,x1=image.getWidth()/3;
            int y0=image.getHeight()*(area==0?46:area==1?41:58)/100,y1=image.getHeight()*(area==0?51:area==1?44:62)/100;
            int[] values=new int[(x1-x0)*(y1-y0)];int n=0;for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++)values[n++]=image.getPixelRGBA(x,y);return values;
        }
    }
    private static double[] sample(int[] pixels){double[] rgb=new double[3];for(int p:pixels){rgb[0]+=p&255;rgb[1]+=p>>8&255;rgb[2]+=p>>16&255;}for(int i=0;i<3;i++)rgb[i]/=pixels.length;return rgb;}
    private static void shot(String name){var mc=Minecraft.getInstance();Screenshot.grab(mc.gameDirectory,(Boolean.getBoolean("reality.externalShaderSmoke")?"shader-":"plain-")+name+".png",mc.getMainRenderTarget(),message->{});}
    private static void check(boolean result,String reason){if(!result)throw new AssertionError(reason);}
}

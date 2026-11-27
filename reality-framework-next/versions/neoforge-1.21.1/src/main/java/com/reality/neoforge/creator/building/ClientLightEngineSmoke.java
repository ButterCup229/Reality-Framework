package com.reality.neoforge.creator.building;

import com.reality.neoforge.RealityMod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.LevelLightEngine;
import java.util.*;

/** Isolated fixture: compare real sliced client engines against vanilla engines
 * sharing identical block inputs. No copied lighting algorithm or mock result. */
final class ClientLightEngineSmoke {
    private static LevelLightEngine reference, sliced;
    private static final Map<BlockPos,BlockState> originals=new LinkedHashMap<>();
    private static int phase, passes, compared, interrupted, unloaded;
    private static int orderIndex;
    private static int ordinaryInputs;
    private static boolean progressedUnderOrdinaryInput;
    private static net.neoforged.neoforge.common.ModConfigSpec.EnumValue<BuildingUpdateOrder> orderSetting;
    private static BuildingUpdateOrder savedOrder;
    private static boolean done;
    private static List<SectionPos> sections;
    static boolean verify(Minecraft mc)throws Exception{
        if(done)return true;
        if(!Boolean.getBoolean("reality.buildingCacheSmoke")||!mc.gameDirectory.toPath().toRealPath().getFileName().toString().equals("run-building-scene-smoke"))
            throw new AssertionError("Unsafe light fixture");
        if(++passes>600)throw new AssertionError("Sliced native light did not converge phase="+phase);
        if(reference==null){
            if(BuildingTransferTuning.buildingWorkflow())selectOrder();
            var source=mc.level.getChunkSource();
            // Delegation preserves real blocks and sky-source heights, but is not a
            // ClientChunkCache: the reference follows the untouched vanilla algorithm.
            LightChunkGetter vanilla=new LightChunkGetter(){
                public LightChunk getChunkForLighting(int x,int z){return source.getChunkForLighting(x,z);}
                public BlockGetter getLevel(){return mc.level;}
            };
            boolean sky=mc.level.dimensionType().hasSkyLight();
            reference=new LevelLightEngine(vanilla,true,sky);sliced=new LevelLightEngine(source,true,sky);
            sections=new ArrayList<>();
            for(int x=43;x<=46;x++)for(int z=43;z<=45;z++){
                var chunk=source.getChunkNow(x,z);if(chunk==null)throw new AssertionError("Missing light fixture chunk");
                for(int y=mc.level.getMinSection();y<mc.level.getMaxSection();y++){
                    var s=SectionPos.of(x,y,z);sections.add(s);
                    boolean empty=chunk.getSection(mc.level.getSectionIndexFromSectionY(y)).hasOnlyAir();
                    reference.updateSectionStatus(s,empty);sliced.updateSectionStatus(s,empty);
                }
                var p=new ChunkPos(x,z);reference.setLightEnabled(p,true);sliced.setLightEnabled(p,true);
                reference.propagateLightSources(p);sliced.propagateLightSources(p);
            }
        }
        if(BuildingTransferTuning.buildingWorkflow()&&phase==1&&ordinaryInputs<80){
            // An endless ordinary stream must not starve queued building work.
            // Deliberately outside the building scope, against both real engines.
            var pos=new BlockPos(704+(ordinaryInputs++%32),88,708);
            reference.checkBlock(pos);sliced.checkBlock(pos);
        }
        drainReference();
        sliced.runLightUpdates();
        // Supersede source changes while a native wave is still unfinished.
        if(phase==1&&sliced.hasLightWork()&&interrupted==0){
            interrupted++;
            int i=0;for(var p:originals.keySet())if((i++&1)==0)change(mc,p,Blocks.STONE.defaultBlockState());
            drainReference();
        }
        if(phase==5&&sliced.hasLightWork()&&unloaded==0){
            unloaded++;
            // Native section removal may arrive while propagation still owns queued
            // positions. Both engines must publish the same removal after settling.
            for(var s:sections){
                reference.updateSectionStatus(s,true);sliced.updateSectionStatus(s,true);
                for(var layer:LightLayer.values()){
                    reference.queueSectionData(layer,s,null);sliced.queueSectionData(layer,s,null);
                }
            }
            for(int x=43;x<=46;x++)for(int z=43;z<=45;z++){
                var p=new ChunkPos(x,z);reference.setLightEnabled(p,false);sliced.setLightEnabled(p,false);
            }
            drainReference();
        }
        boolean pending=sliced.hasLightWork();
        if(BuildingTransferTuning.buildingWorkflow()&&phase==1&&ordinaryInputs<80){
            if(!pending)progressedUnderOrdinaryInput=true;
            return false;
        }
        if(pending)return false;
        compare();
        if(phase==0){
            for(int x=711;x<=727;x+=2)for(int z=707;z<=719;z+=2){
                var p=new BlockPos(x,90,z);originals.put(p,mc.level.getBlockState(p));change(mc,p,Blocks.GLOWSTONE.defaultBlockState());
            }
            // A tiny source fixture can finish before the real 2ms allowance on a
            // warm JVM. Exercise an actual pending wave without weakening the
            // mid-wave edit assertion or changing the production budget.
            enqueueChecks();
            phase=1;return false;
        }
        if(phase==1){
            if(interrupted==0)throw new AssertionError("No partial-wave edit was exercised");
            if(BuildingTransferTuning.buildingWorkflow()&&!progressedUnderOrdinaryInput)
                throw new AssertionError("Building light was starved until ordinary input stopped");
            originals.forEach((p,state)->change(mc,p,state));phase=2;return false;
        }
        if(phase==2){
            // Incoming authoritative empty arrays followed by local repair, including
            // a vertical boundary. Both engines must settle to identical visible bytes.
            for(var layer:LightLayer.values())for(int y=4;y<=6;y++){
                var s=SectionPos.of(44,y,44);
                reference.queueSectionData(layer,s,new DataLayer());sliced.queueSectionData(layer,s,new DataLayer());
            }
            phase=3;return false;
        }
        if(phase==3){
            for(int x=704;x<720;x++)for(int z=704;z<720;z++)for(int y=64;y<112;y++){
                var p=new BlockPos(x,y,z);reference.checkBlock(p);sliced.checkBlock(p);
            }
            phase=4;return false;
        }
        if(phase==4){enqueueChecks();phase=5;return false;}
        if(unloaded==0)throw new AssertionError("No partial-wave unload was exercised");
        if(BuildingTransferTuning.buildingWorkflow()){
            var workflow=com.reality.neoforge.client.render.block.ClientLightScheduler.workflowDiagnostics();
            if(workflow.waves()<2||workflow.checks()<65536||workflow.publications()==0)throw new AssertionError("Building light workflow was not exercised: "+workflow);
            RealityMod.LOGGER.info("CLIENT_LIGHT_WORKFLOW_PASS {}",workflow);
            RealityMod.LOGGER.info("CLIENT_LIGHT_ORDER_EXACT_PASS order={} compared_layers_total={} partial_edits={} partial_unloads={} ordinary_live_progress={}",BuildingUpdateOrder.values()[orderIndex],compared,interrupted,unloaded,progressedUnderOrdinaryInput);
            if(++orderIndex<BuildingUpdateOrder.values().length){
                reference=sliced=null;originals.clear();phase=passes=interrupted=unloaded=ordinaryInputs=0;progressedUnderOrdinaryInput=false;return false;
            }
            orderSetting.set(savedOrder);
        }
        done=true;RealityMod.LOGGER.info("CLIENT_LIGHT_EXACT_PASS phases=6 compared_layers={} partial_edits={} partial_unloads={} passes={}",compared,interrupted,unloaded,passes);
        return true;
    }
    @SuppressWarnings("unchecked") private static void selectOrder()throws Exception{
        if(orderSetting==null){
            var field=com.reality.neoforge.client.refresh.ClientRenderConfig.class.getDeclaredField("BUILDING_ORDER");field.setAccessible(true);
            orderSetting=(net.neoforged.neoforge.common.ModConfigSpec.EnumValue<BuildingUpdateOrder>)field.get(null);savedOrder=orderSetting.get();
        }
        orderSetting.set(BuildingUpdateOrder.values()[orderIndex]);
    }
    private static void enqueueChecks(){
        var refresh=com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance();refresh.beginBuildingBatch();
        try{
        for(int x=704;x<736;x++)for(int z=704;z<736;z++)for(int y=64;y<128;y++){
            var p=new BlockPos(x,y,z);reference.checkBlock(p);sliced.checkBlock(p);
        }
        }finally{refresh.endBuildingBatch();}
    }
    private static void change(Minecraft mc,BlockPos p,BlockState state){
        var refresh=com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance();refresh.beginBuildingBatch();
        try{mc.level.setBlock(p,state,2);reference.checkBlock(p);sliced.checkBlock(p);}finally{refresh.endBuildingBatch();}
    }
    private static void drainReference(){for(int i=0;reference.hasLightWork();i++){
        if(i>64)throw new AssertionError("Vanilla reference did not converge");reference.runLightUpdates();
    }}
    private static void compare(){
        for(var layer:LightLayer.values())for(var s:sections){
            var a=reference.getLayerListener(layer).getDataLayerData(s);var b=sliced.getLayerListener(layer).getDataLayerData(s);
            if(a==null&&b==null)continue;
            if(a==null||b==null||!Arrays.equals(a.getData(),b.getData()))throw new AssertionError("Native light differs phase="+phase+" "+layer+" "+s);
            compared++;
        }
    }
}

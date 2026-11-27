package com.reality.neoforge.creator.building;

import com.google.gson.GsonBuilder;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.client.buildingcache.ClientBuildingCache;
import com.reality.neoforge.client.render.block.NativeVisualLighting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Only invoked by the marked, isolated flight fixture after its measured leg.
 * Publish an actual higher-priority card, open its roof, then withdraw it. */
final class OuterGodOverlaySmoke {
    private final Minecraft mc;
    private final BuildingSceneStore store;
    private final ServerPlayer actor;
    private final Path output;
    private final long seed;
    private final String scene = UUID.randomUUID().toString();
    private final BlockPos center, control, witness;
    private final boolean shaft;
    private final int top, flagsBefore;
    private final Map<BlockPos,BlockState> before=new LinkedHashMap<>();
    private final List<Map<String,Object>> rows=new ArrayList<>();
    private int state,stable;
    private final int controlLight;
    private CompletableFuture<Void> command;
    private long deadline;

    OuterGodOverlaySmoke(Minecraft mc,ServerPlayer actor,BuildingSceneStore store,BuildingScene.Recording record,
                         String god,String ship,int leg,Path folder,long seed) throws Exception {
        this.mc=mc;this.actor=actor;this.store=store;this.seed=seed;
        output=folder.resolve("random-overlay-"+leg+".json");
        var random=new Random(seed);
        shaft=leg==0 && !"0".equals(System.getenv("RF_PORTABLE_SKY"));
        if(shaft){
            var cut=chooseShaft(mc.level,record,god,ship,random);
            center=cut.bottom;top=cut.roofY;witness=center;flagsBefore=cut.flags;
        }else{
            center=choose(mc.level,record,leg==0?god:ship,ship,leg==0,random);
            top=center.getY()+3;witness=center.above(2);flagsBefore=0;
        }
        control=witness.offset(19,0,3);
        controlLight=mc.level.getBrightness(LightLayer.SKY,control);
        for(var p:BlockPos.betweenClosed(minimum(),maximum())){
            var at=p.immutable();before.put(at,mc.level.getBlockState(at));
        }
        verifyLight("before",shaft);
        schedule();
    }
    private BlockPos minimum(){return shaft?center:center.offset(-1,-1,-1);}
    private BlockPos maximum(){return shaft?new BlockPos(center.getX(),top,center.getZ()):center.offset(1,3,1);}
    private record Cut(BlockPos bottom,int roofY,int flags){}
    private static Cut chooseShaft(ClientLevel level,BuildingScene.Recording record,String god,String ship,Random rng){
        var box=record.config().boxFor(god);var other=record.config().boxFor(ship);
        var candidates=new ArrayList<SectionPos>();
        for(int x=box.min().x()>>4;x<=(box.max().x()>>4);x++)for(int z=box.min().z()>>4;z<=(box.max().z()>>4);z++){
            if(!level.hasChunk(x,z))continue;
            for(int y=box.min().y()>>4;y<=(box.max().y()>>4);y++){
                var section=SectionPos.of(x,y,z);
                if(com.reality.neoforge.client.refresh.ClientBuildingSchedule.skyProof(section.asLong())!=0)candidates.add(section);
            }
        }
        Collections.shuffle(candidates,rng);
        for(var section:candidates)for(int tries=0;tries<24;tries++){
            int x=section.minBlockX()+rng.nextInt(16),z=section.minBlockZ()+rng.nextInt(16);
            var bottom=new BlockPos(x,section.maxBlockY(),z);
            if(other.contains(point(bottom))||level.getBrightness(LightLayer.SKY,bottom)!=0)continue;
            var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
            int ray=chunk.getSkyLightSources().getLowestSourceY(x&15,z&15);
            if(ray<=bottom.getY()+1 || ray>bottom.getY()+48)continue;
            var cap=new BlockPos(x,ray-1,z);
            var authored=record.states().get(god).get(point(cap).key());
            if(authored==null || !authored.block().equals(BlockStateParser.serialize(level.getBlockState(cap))))continue;
            boolean safe=true;
            for(var p:BlockPos.betweenClosed(bottom,cap))if(level.getBlockState(p).hasBlockEntity()){safe=false;break;}
            if(safe)return new Cut(bottom,cap.getY(),com.reality.neoforge.client.refresh.ClientBuildingSchedule.skyProof(section.asLong()));
        }
        throw new AssertionError("No short roof opening into one of "+candidates.size()+" real prepared dark sections");
    }
    private static BlockPos choose(ClientLevel level,BuildingScene.Recording record,String id,String ship,
                                   boolean outer,Random rng){
        var box=record.config().boxFor(id);var shipBox=record.config().boxFor(ship);
        for(int n=0;n<30000;n++){
            int x=rng.nextInt(box.min().x()+2,box.max().x()-1),z=rng.nextInt(box.min().z()+2,box.max().z()-1);
            var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
            if(chunk==null)continue;
            int y=chunk.getSkyLightSources().getLowestSourceY(x&15,z&15);
            if(y==Integer.MIN_VALUE || y<=box.min().y()+1 || y>box.max().y()+1 || y+3>=level.getMaxBuildHeight())continue;
            var pos=new BlockPos(x,y-1,z);
            if(outer && shipBox.contains(point(pos)) || !PortableDarkSky.opaque(level.getBlockState(pos)))continue;
            if(outer){
                var authored=record.states().get(id).get(point(pos).key());
                if(authored==null || !authored.block().equals(BlockStateParser.serialize(level.getBlockState(pos))))continue;
            }
            if(level.getBrightness(LightLayer.SKY,pos.above(2))!=15)continue;
            boolean ok=true;
            for(BlockPos at:BlockPos.betweenClosed(pos.offset(-1,-1,-1),pos.offset(1,3,1))){
                if(!level.hasChunkAt(at)||level.getBlockState(at).hasBlockEntity()){ok=false;break;}
            }
            if(ok)return pos;
        }
        throw new AssertionError("No exposed, loaded roof in the actual card "+id);
    }
    private static BuildingScene.Pos point(BlockPos p){return new BuildingScene.Pos(p.getX(),p.getY(),p.getZ());}
    private BlockState block(BlockPos p,int s){
        if(s==2)return before.get(p);
        if(shaft)return s==1 && p.getY()==top?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState();
        int dy=p.getY()-center.getY();
        boolean wall=p.getX()!=center.getX() || p.getZ()!=center.getZ() || dy==-1 || dy==3 && s==0;
        return wall?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState();
    }
    private void schedule(){
        stable=0;deadline=System.nanoTime()+60_000_000_000L;
        int s=state;
        command=mc.getSingleplayerServer().submit(()->{
            try{
                var entry=store.get(scene);
                if(s==2){store.remove(scene,entry.revision());}
                else{
                    if(s==0 && entry!=null)throw new AssertionError("Overlay identity collision");
                    var original=new HashMap<String,BuildingScene.Cell>();
                    var cells=new HashMap<String,BuildingScene.Cell>();
                    for(var p:before.keySet()){
                        original.put(point(p).key(),new BuildingScene.Cell(BlockStateParser.serialize(actor.serverLevel().getBlockState(p))));
                        cells.put(point(p).key(),new BuildingScene.Cell(BlockStateParser.serialize(block(p,s))));
                    }
                    var box=new BuildingScene.Box(point(minimum()),point(maximum()));
                    var cfg=new BuildingScene.Config(scene,"QA roof",actor.level().dimension().location().toString(),box,100,List.of(),
                            new BuildingScene.Flow(List.of(),List.of()),false);
                    var data=new BuildingScene.Recording(cfg,original,cells,Map.of()).markInitialized("base");
                    store.publish(data,entry==null?0:entry.revision());
                }
                BuildingSceneService.refresh(actor);
                for(var p:before.keySet()){
                    var actual=BuildingSceneService.visual(actor,p,actor.serverLevel().getBlockState(p));
                    if(actual!=block(p,s))throw new AssertionError("Server priority mismatch "+p+" "+actual+" expected "+block(p,s));
                }
            }catch(Exception ex){throw new java.util.concurrent.CompletionException(ex);}
        });
    }
    private void verifyLight(String tag,boolean covered){
        var level=mc.level;var targets=new ArrayList<ChunkPos>();
        var box=new BuildingScene.Box(point(center.offset(-2,-2,-2)),point(center.offset(2,4,2)));
        var input=OuterGodSkyOnlyComparison.collect(level,box,targets);
        var engine=new LevelLightEngine(input,false,true);var sky=engine.getLayerListener(LightLayer.SKY);
        for(var col:input.columns.values()){
            var c=col.chunk();col.sources().fillFrom(c);
            for(int i=0;i<c.getSectionsCount();i++)if(!c.getSection(i).hasOnlyAir())
                sky.updateSectionStatus(SectionPos.of(c.getPos(),c.getSectionYFromSectionIndex(i)),false);
        }
        sky.runLightUpdates();
        for(var col:input.columns.values())sky.propagateLightSources(col.chunk().getPos());
        do{sky.runLightUpdates();}while(sky.hasLightWork());
        int checked=0,differences=0;
        // Include the entire shaft below the roof and a lateral band crossing its four walls.
        for(int y=level.getMinBuildHeight();y<=top+1;y++)
            for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++){
                var p=new BlockPos(center.getX()+dx,y,center.getZ()+dz);checked++;
                if(level.getBrightness(LightLayer.SKY,p)!=sky.getLightValue(p))differences++;
            }
        int eye=level.getBrightness(LightLayer.SKY,witness),unchanged=level.getBrightness(LightLayer.SKY,control);
        rows.add(Map.of("stage",tag,"samples",checked,"differentFromFreshSky",differences,"room",eye,"control",unchanged));
        if(differences>0 || eye!=(covered?0:15) || unchanged!=controlLight)
            throw new AssertionError("Real overlay skylight seed="+seed+" at="+center+" "+rows);
    }
    boolean tick() throws Exception {
        if(System.nanoTime()>deadline)throw new AssertionError("Timed out on actual small card "+state+" at "+center+" sky="+mc.level.getBrightness(LightLayer.SKY,witness));
        if(!command.isDone())return false;
        command.join();
        for(var p:before.keySet())if(mc.level.getBlockState(p)!=block(p,state)){stable=0;return false;}
        if(ClientBuildingCache.structurePending()||NativeVisualLighting.hasPending()){stable=0;return false;}
        if(++stable<12)return false;
        var stages=shaft?List.of("openShaft","replug","off"):List.of("closed","open","off");
        verifyLight(stages.get(state),shaft?state!=0:state==0);
        if(++state<3){schedule();return false;}
        var result=new LinkedHashMap<String,Object>();
        result.put("seed",seed);result.put("center",List.of(center.getX(),center.getY(),center.getZ()));
        result.put("priority",100);result.put("geometry",shaft?"1x"+(top-center.getY()+1)+"x1":"3x5x3");result.put("boardId",scene);
        result.put("roofY",top);result.put("originalPakProof",flagsBefore);
        result.put("structureChecksPerState",before.size());result.put("states",rows);
        Files.writeString(output,new GsonBuilder().setPrettyPrinting().create().toJson(result));
        return true;
    }
    void cleanup(){
        mc.getSingleplayerServer().submit(()->{
            try{var entry=store.get(scene);if(entry!=null){store.remove(scene,entry.revision());BuildingSceneService.refresh(actor);}}
            catch(Exception ex){throw new java.util.concurrent.CompletionException(ex);}
        }).join();
    }
}

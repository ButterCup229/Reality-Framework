package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Disposable server test: repeated chunk-boundary crossings, no actual play client or save. */
@GameTestHolder("reality_building_boundary_qa") @PrefixGameTestTemplate(false)
public final class BuildingBoundaryGameTests {
    @GameTest(template="empty",timeoutTicks=1200)
    public static void five_card_cold_projection_is_lazy_and_local_edits_stay_local(GameTestHelper h)throws Exception{
        var make=BuildingStressGameTests.class.getDeclaredMethod("seed",int.class);make.setAccessible(true);
        var data=(BuildingScene.Recording)make.invoke(null,64);var sources=new ArrayList<Map<String,BuildingScene.ProjectionSlice>>();
        for(int i=0;i<5;i++)sources.add(data.projectionSlices("base"));
        java.util.function.Function<String,net.minecraft.world.level.block.state.BlockState> parse=text->switch(text){case "minecraft:stone"->net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();case "minecraft:glass"->net.minecraft.world.level.block.Blocks.GLASS.defaultBlockState();default->net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();};
        long start=System.nanoTime();var map=new BuildingProjectionMap(sources,Collections.nCopies(5,false),parse,state->false);var changed=map.difference(null);var chunks=map.chunks();var overlay=new BuildingViewOverlay(map);var legacy=new BuildingSetOverlay(map.legacy());
        double cold=(System.nanoTime()-start)/1e6;check(map.resolvedSections()==0,"cold composition must not resolve any cell, including overlay constructors");
        var p=new BlockPos(0,80,0);check(map.get(p).is(net.minecraft.world.level.block.Blocks.STONE),"first layer selected");check(map.resolvedSections()==1,"one point resolves only its section");
        overlay.put(p,net.minecraft.world.level.block.Blocks.GLASS.defaultBlockState());check(map.get(p).is(net.minecraft.world.level.block.Blocks.STONE),"private edit never mutates snapshot");check(!legacy.contains(p),"modern layer not legacy");
        var nextData=data.edit("base",new BuildingScene.Pos(0,80,0),"minecraft:air","minecraft:glass");
        var nextSources=new ArrayList<>(sources);nextSources.set(0,nextData.projectionSlices("base"));var next=new BuildingProjectionMap(nextSources,Collections.nCopies(5,false),parse,state->false);var delta=next.difference(map);
        check(delta.size()==4096,"one edit invalidates just one projection section");check(next.resolvedSections()==0,"change calculation never flattens cell data");check(next.get(p).is(net.minecraft.world.level.block.Blocks.GLASS),"new section carries edit");
        var host=new BuildingPendingSet();host.addChunks(changed,Set.of(ChunkPos.asLong(0,0)));check(host.size()==16384,"unwatched regions never enter network queue");
        long[] times=new long[100];for(int i=0;i<times.length;i++){start=System.nanoTime();var snapshot=new BuildingProjectionMap(nextSources,Collections.nCopies(5,false),parse,state->false);snapshot.difference(map);times[i]=System.nanoTime()-start;check(snapshot.resolvedSections()==0,"repeat selection is metadata-only");}
        Arrays.sort(times);RealityMod.LOGGER.info("BUILDING_LAZY_FIVE_CARD_PASS source_cells=1310720 cold_ms={} switch_p50_ms={} switch_p95_ms={} switch_max_ms={} one_edit_sections=1; metadata only, GPU/WAN excluded",cold,times[50]/1e6,times[94]/1e6,times[99]/1e6);h.succeed();
    }
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static Object field(Class<?> type,Object target,String name)throws Exception{var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(target);}
    @SuppressWarnings("unchecked") private static BuildingPendingSet pending(ExternalEditorGameTests.Actor actor)throws Exception{
        var views=(Map<UUID,?>)field(BuildingSceneService.class,null,"views");var view=views.get(actor.getUUID());return (BuildingPendingSet)field(view.getClass(),view,"pending");
    }
    @GameTest(template="empty",timeoutTicks=1200)
    public static void million_cell_chunk_reentry_is_slice_bounded(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var original=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=original.resolve("boundary-p88-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);
        var b=new ExternalEditorGameTests.Actor(level);b.setGameMode(GameType.SURVIVAL);
        var online=ExternalEditorGameTests.onlineForTest(server,a,b);
        try{
            var make=BuildingStressGameTests.class.getDeclaredMethod("seed",int.class);make.setAccessible(true);
            var recording=(BuildingScene.Recording)make.invoke(null,112); // 112 x 64 x 112 = 802,816 positions.
            var document=BuildingStressGameTests.class.getDeclaredMethod("document",BuildingScene.Config.class);document.setAccessible(true);
            var doc=(JsonObject)document.invoke(null,recording.config());
            BuildingSceneService.start(server,isolated);
            var store=(BuildingSceneStore)field(BuildingSceneService.class,null,"store");store.record(recording,0);store.publish(recording.config().id(),1);
            ExternalVariableService.execute(a,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());
            for(var player:List.of(a,b)){
                mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
                mod.getHolderBridge().ofPlayer(player).set(VariableId.parse("buildingstress:view"),0);
                long start=System.nanoTime();BuildingSceneService.refresh(player);
                RealityMod.LOGGER.info("BUILDING_BOUNDARY_COLD player={} ms={}",player==a?"host":"guest",(System.nanoTime()-start)/1e6);pending(player).clear();
            }
            var chunk=level.getChunk(2,2);var neighboring=level.getChunk(3,2);var block=new BlockPos(32,80,32);
            int buildsA=BuildingSceneService.fullBuilds(a),buildsB=BuildingSceneService.fullBuilds(b);
            long[] samples=new long[200];
            for(int repeat=0;repeat<samples.length;repeat++){
                long start=System.nanoTime();
                for(var player:List.of(a,b)){
                    BuildingSceneService.sent(new ChunkWatchEvent.Sent(player,chunk,level));
                    BuildingSceneService.sent(new ChunkWatchEvent.Sent(player,neighboring,level));
                    check(pending(player).size()==32768,"two dense columns queued once");
                    BuildingSceneService.unwatch(new ChunkWatchEvent.UnWatch(player,new ChunkPos(2,2),level));
                    check(pending(player).size()==16384&&!pending(player).contains(block),"unwatch drops only departing column");
                    BuildingSceneService.sent(new ChunkWatchEvent.Sent(player,chunk,level));
                    check(pending(player).size()==32768&&pending(player).contains(block),"re-entry restores pending projection");
                    pending(player).clear();
                }
                samples[repeat]=System.nanoTime()-start;
            }
            Arrays.sort(samples);check(BuildingSceneService.fullBuilds(a)==buildsA&&BuildingSceneService.fullBuilds(b)==buildsB,"movement never rebuilds the whole building");
            // Draining or changing one viewer cannot mutate shared per-chunk masks.
            BuildingSceneService.sent(new ChunkWatchEvent.Sent(a,chunk,level));BuildingSceneService.sent(new ChunkWatchEvent.Sent(b,chunk,level));
            var it=pending(a).iterator();for(int i=0;i<64;i++){it.next();it.remove();}check(pending(b).size()==16384,"guest queue independent of host drain");
            RealityMod.LOGGER.info("BUILDING_BOUNDARY_PASS cells=802816 players=2 rounds=200 p50_ms={} p95_ms={} max_ms={}; no full rebuild, unload/reentry complete, viewer queues isolated",samples[100]/1e6,samples[189]/1e6,samples[199]/1e6);
            h.succeed();
        }finally{online.run();a.discard();b.discard();BuildingSceneService.start(server,original);}
    }
}

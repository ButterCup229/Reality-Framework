package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** One observer and 96 coordinates. Correctness/security checks, not a load benchmark. */
@GameTestHolder("reality_building_manifest_qa") @PrefixGameTestTemplate(false)
public final class BuildingManifestGameTests {
    private static Object field(Class<?> type,Object instance,String name)throws Exception{var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(instance);}
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static void record(BuildingSceneStore store,String id,BlockPos origin,int width,int priority,String state,String dimension)throws Exception{
        var box=new BuildingScene.Box(new BuildingScene.Pos(origin.getX(),origin.getY(),origin.getZ()),new BuildingScene.Pos(origin.getX()+width-1,origin.getY()+3,origin.getZ()+3));
        var config=new BuildingScene.Config(id,"清单正确性",dimension,box,priority,List.of(),new BuildingScene.Flow(List.of(),List.of()),false);
        var original=new HashMap<String,BuildingScene.Cell>();var shown=new HashMap<String,BuildingScene.Cell>();
        for(int x=0;x<width;x++)for(int z=0;z<4;z++)for(int y=0;y<4;y++){var p=origin.offset(x,y,z);String key=new BuildingScene.Pos(p.getX(),p.getY(),p.getZ()).key();original.put(key,new BuildingScene.Cell("minecraft:air"));shown.put(key,new BuildingScene.Cell(state));}
        store.record(BuildingScene.Recording.empty(config).capture("base",original,shown).markInitialized("base"),0);store.publish(id,1);
    }
    @GameTest(template="empty",timeoutTicks=300)
    public static void layered_manifest_authority_and_native_recovery(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var unregister=ExternalEditorGameTests.onlineForTest(server,actor);var closed=new java.util.concurrent.atomic.AtomicBoolean();
        Runnable cleanup=()->{if(closed.compareAndSet(false,true)){unregister.run();actor.discard();BuildingSceneService.start(server,root);}};
        try{
            BuildingSceneService.start(server,root.resolve("manifest-qa-"+UUID.randomUUID()));
            var store=(BuildingSceneStore)field(BuildingSceneService.class,null,"store");var section=SectionPos.of(h.absolutePos(new BlockPos(2,32,2)));var origin=section.origin();
            h.getLevel().getChunk(section.x(),section.z());
            record(store,UUID.randomUUID().toString(),origin,4,2,"minecraft:glass",h.getLevel().dimension().location().toString());
            record(store,UUID.randomUUID().toString(),origin,6,1,"minecraft:stone",h.getLevel().dimension().location().toString());
            BuildingSceneService.refresh(actor);
            var session=((Map<?,?>)field(BuildingCacheServer.class,null,"sessions")).get(actor.getUUID());var id=(UUID)field(session.getClass(),session,"id");
            BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.READY,id,0,"",""));
            var mask=new BitSet(4096);for(int x=0;x<6;x++)for(int z=0;z<4;z++)for(int y=0;y<4;y++)mask.set((x<<8)|(z<<4)|y);
            var view=((Map<?,?>)field(BuildingSceneService.class,null,"views")).get(actor.getUUID());var snapshot=field(view.getClass(),view,"snapshot");var projection=(BuildingProjectionMap)field(snapshot.getClass(),snapshot,"blocks");
            check(projection.resolvedSections()==0,"manifest must not require expanded server projection");
            BuildingCacheServer.useOrCompose(actor,section,mask);
            h.startSequence().thenWaitUntil(()->{try{check(!((Map<?,?>)field(BuildingCacheServer.class,null,"plans")).isEmpty(),"worker pending");}catch(GameTestAssertException e){throw e;}catch(Exception e){throw new RuntimeException(e);}}).thenExecute(()->{try{
                @SuppressWarnings("unchecked") var offered=(Map<String,?>)field(session.getClass(),session,"offered");check(offered.size()==2,"only the two visible layer fragments are offered");
                for(String hash:List.copyOf(offered.keySet()))BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.HAVE,id,0,hash,""));
                check(BuildingCacheServer.useOrCompose(actor,section,mask)==BuildingCacheServer.ComposeResult.APPLIED,"warm recipe sends a versioned manifest");
                check(projection.resolvedSections()==0,"warm path must not expand/resolve server cells");
                var outside=(BitSet)mask.clone();outside.set(4095);check(BuildingCacheServer.useOrCompose(actor,section,outside)==BuildingCacheServer.ComposeResult.UNUSED,"removed/outside coverage requires original-world restoration");
                var used=(BuildingUseHistory<?>)field(session.getClass(),session,"used");
                @SuppressWarnings("unchecked") var sent=(Map<?,Long>)field(session.getClass(),session,"latestUses");
                long sequence=sent.values().iterator().next();
                var last=used.get(sequence);check(last!=null,"manifest retains its repair identity");
                String hash=(String)field(last.getClass(),last,"hash");
                BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.FALLBACK,id,sequence,hash,""));
                check(BuildingCacheServer.useOrCompose(actor,section,mask)==BuildingCacheServer.ComposeResult.UNUSED,"failure cannot loop straight back to the same manifest");
                check(!BuildingCacheServer.useOrOffer(actor,section,Map.of(origin,Blocks.GLASS.defaultBlockState()),Map.of(origin,true)),"forced native repair is consumed even for a small native batch");
                var edits=(BuildingViewOverlay)field(view.getClass(),view,"blocks");edits.put(origin,Blocks.GOLD_BLOCK.defaultBlockState());check(BuildingSceneService.cacheLayers(actor,section).isEmpty(),"uncommitted edit overlay cannot use the old recipe");
                h.getLevel().setBlock(origin.offset(10,0,10),Blocks.CHEST.defaultBlockState(),3);check(!BuildingSceneService.cacheSectionSafe(actor,section),"functional native block retains authority");h.getLevel().setBlock(origin.offset(10,0,10),Blocks.AIR.defaultBlockState(),3);
                check(!BuildingSceneService.cachePaletteSafe(actor,Set.of("minecraft:chest")),"functional target cannot enter a structural recipe");
                RealityMod.LOGGER.info("BUILDING_MANIFEST_AUTHORITY_PASS two layers; 96 cells; no server projection expansion on warm path; removed coverage, live edit, native chest and failure guards");h.succeed();
            }catch(Throwable error){throw new RuntimeException(error);}finally{cleanup.run();}});
            h.runAtTickTime(290,cleanup);
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

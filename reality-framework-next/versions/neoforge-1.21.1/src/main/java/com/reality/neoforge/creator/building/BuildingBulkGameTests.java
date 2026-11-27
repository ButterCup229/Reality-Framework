package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.*;
import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.network.creator.BuildingCacheRequest;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

/** Exercises real async preparation and native restoration without requiring a graphical client. */
@GameTestHolder("reality_building_manifest_qa") @PrefixGameTestTemplate(false)
public final class BuildingBulkGameTests {
    private static Object field(Class<?> type,Object instance,String name)throws Exception{var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(instance);}
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}

    @GameTest(template="empty",batch="patterns")
    public static void repeated_card_edges_require_identical_ownership_and_native_states(GameTestHelper h)throws Exception{
        // A single blank card cuts the same eight rows out of two different sections.
        var box=new BuildingScene.Box(new BuildingScene.Pos(-32,8,0),new BuildingScene.Pos(-1,15,15));
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"edges",h.getLevel().dimension().location().toString(),
                box,1,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var data=BuildingScene.Recording.empty(config).markInitialized("base");
        var left=new BuildingScene.Pos(-2,0,0);var right=new BuildingScene.Pos(-1,0,0);
        var projections=data.cardProjectionSlices("base",List.of(left,right));
        var a=List.of(projections.get(left.key()));var b=List.of(projections.get(right.key()));
        var sa=SectionPos.of(-2,0,0);var sb=SectionPos.of(-1,0,0);
        var nativeAir=new net.minecraft.world.level.chunk.PalettedContainer<>(net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY,
                Blocks.AIR.defaultBlockState(),net.minecraft.world.level.chunk.PalettedContainer.Strategy.SECTION_STATES);
        var pattern=BuildingBulkSection.uniform(a,nativeAir,sa);
        check(pattern!=null&&pattern.equals(BuildingBulkSection.uniform(b,nativeAir,sb)),"translated edges share their key");
        var bytes=BuildingBulkSection.prepare(a,nativeAir,sa);
        check(bytes.hash().equals(BuildingBulkSection.prepare(b,nativeAir,sb).hash()),"matching patterns encode identically");
        check(bytes.managed().cardinality()==2048&&!bytes.managed().get(7)&&bytes.managed().get(8),
                "only the upper eight rows are owned even when both sides are air");
        checkInputsMatch(bytes,BuildingBulkSection.constantInput(pattern));
        var shifted=new BuildingScene.Box(box.min(),new BuildingScene.Pos(-1,14,15));
        var otherConfig=new BuildingScene.Config(config.id(),"edges",config.dimension(),shifted,1,List.of(),config.flow(),true);
        var other=BuildingScene.Recording.empty(otherConfig).markInitialized("base").cardProjectionSlices("base",List.of(left)).get(left.key());
        check(!pattern.equals(BuildingBulkSection.uniform(List.of(other),nativeAir,sa)),"one changed boundary changes the key");
        check(BuildingBulkSection.uniform(List.of(a.getFirst(),other),nativeAir,sa)==null,"overlapping card layers require composition");
        var stone=new net.minecraft.world.level.chunk.PalettedContainer<>(net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY,
                Blocks.STONE.defaultBlockState(),net.minecraft.world.level.chunk.PalettedContainer.Strategy.SECTION_STATES);
        check(!pattern.equals(BuildingBulkSection.uniform(a,stone,sa)),"the native exterior participates in the key");
        nativeAir.set(0,0,0,Blocks.STONE.defaultBlockState());
        check(BuildingBulkSection.uniform(a,nativeAir,sa)==null,"an outside-world edit invalidates the native proof");
        var sparse=Map.of(new BuildingScene.Pos(-32,9,0).key(),new BuildingScene.Cell("minecraft:air"));
        var partial=new BuildingScene.ProjectionSlice(sparse,sparse,sparse,box,box,true,true,true);
        check(BuildingBulkSection.uniform(List.of(partial),stone,sa)==null,"a sparse source cannot claim the whole clipped box");
        h.succeed();
    }
    private static void checkInputsMatch(BuildingBulkSection.Prepared original,BuildingBulkSection.Prepared inputs)throws Exception{
        var expected=BuildingCacheBlob.decode(original.bytes());var actual=BuildingCacheBlob.decode(inputs.bytes());
        for(int i=0;i<4096;i++)check(expected.state(i).equals(actual.state(i))&&expected.managed(i)==actual.managed(i),
                "client compilation preserves the state and ownership at "+i);
    }

    @GameTest(template="empty",batch="uniform",timeoutTicks=200)
    public static void identical_full_air_reuses_preparation_but_keeps_native_ownership_separate(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var unregister=ExternalEditorGameTests.onlineForTest(server,actor);var closed=new java.util.concurrent.atomic.AtomicBoolean();
        Runnable cleanup=()->{if(closed.compareAndSet(false,true)){unregister.run();actor.discard();BuildingSceneService.start(server,root);}};
        try{
            BuildingSceneService.start(server,root.resolve("uniform-qa-"+UUID.randomUUID()));
            var store=(BuildingSceneStore)field(BuildingSceneService.class,null,"store");
            var section=SectionPos.of(h.absolutePos(new BlockPos(2,64,2)));var origin=section.origin();
            var box=new BuildingScene.Box(new BuildingScene.Pos(origin.getX(),origin.getY(),origin.getZ()),new BuildingScene.Pos(origin.getX()+15,origin.getY()+31,origin.getZ()+15));
            var config=new BuildingScene.Config(UUID.randomUUID().toString(),"uniform",h.getLevel().dimension().location().toString(),box,1,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
            var data=BuildingScene.Recording.empty(config).markInitialized("base");store.record(data,0);store.publish(config.id(),1);
            @SuppressWarnings("unchecked")var watching=(Map<UUID,Set<Long>>)field(BuildingSceneService.class,null,"watching");
            watching.put(actor.getUUID(),new HashSet<>(Set.of(net.minecraft.world.level.ChunkPos.asLong(section.x(),section.z()))));
            BuildingSceneService.refresh(actor);
            var session=((Map<?,?>)field(BuildingCacheServer.class,null,"sessions")).get(actor.getUUID());var sessionId=(UUID)field(session.getClass(),session,"id");
            BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.READY,sessionId,0,BuildingCacheRequest.BULK_WINDOW,""));
            var mask=new BitSet(4096);mask.set(0,4096);
            h.startSequence().thenWaitUntil(()->{try{check(!((Map<?,?>)field(BuildingCacheServer.class,null,"uniformBulk")).isEmpty(),"await constant content preparation");}catch(GameTestAssertException e){throw e;}catch(Exception e){throw new RuntimeException(e);}}).thenExecute(()->{try{
                var before=BuildingCacheServer.bulkDiagnostics(actor);
                check(BuildingCacheServer.useBulk(actor,section,mask,false)==BuildingCacheServer.ComposeResult.APPLIED_AIR,"air bypasses ordinary send count using prepared content");
                var after=BuildingCacheServer.bulkDiagnostics(actor);check(after.jobs()==before.jobs()&&after.uniformHits()==before.uniformHits()+1,"reuse does not schedule another encoding job");
                var sparse=new BitSet(4096);sparse.set(0,128);
                check(BuildingCacheServer.useBulk(actor,section,sparse)==BuildingCacheServer.ComposeResult.UNUSED,"ordinary small edits retain their previous route");
                check(BuildingCacheServer.useBulk(actor,section,sparse,true,true)==BuildingCacheServer.ComposeResult.APPLIED_AIR,"large batch admits the same sparse section through the guarded bulk route");
                @SuppressWarnings("unchecked") var flights=(NavigableSet<Long>)field(session.getClass(),session,"bulkInFlight");
                @SuppressWarnings("unchecked") var airFlights=(NavigableSet<Long>)field(session.getClass(),session,"airInFlight");
                while(flights.size()<192)check(BuildingCacheServer.useBulk(actor,section,mask,false)==BuildingCacheServer.ComposeResult.APPLIED_AIR,"bounded air burst uses shared credits");
                check(BuildingCacheServer.useBulk(actor,section,mask,false)==BuildingCacheServer.ComposeResult.PREPARING,"air cannot exceed bounded outstanding work");
                @SuppressWarnings("unchecked") var batchFlights=(NavigableSet<Long>)field(session.getClass(),session,"batchAirInFlight");
                // Tag the same real sends as negotiated air entries to exercise the
                // actual READY/FALLBACK handlers without inventing a fake network channel.
                batchFlights.addAll(flights);
                BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.READY,UUID.randomUUID(),flights.last(),BuildingCacheRequest.BULK_WINDOW,""));
                check(batchFlights.size()==192,"another session cannot release air work");
                long watermark=flights.stream().skip(99).findFirst().orElseThrow();
                BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.READY,sessionId,watermark,BuildingCacheRequest.BULK_WINDOW,""));
                check(flights.size()==92&&airFlights.size()==92,"acknowledgement releases ordinary and air accounting together");
                check(batchFlights.size()==92,"batch air acknowledgement releases exactly the completed prefix");
                long last=flights.last();var used=((BuildingUseHistory<?>)field(session.getClass(),session,"used")).get(last);
                String hash=(String)field(used.getClass(),used,"hash");
                BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.FALLBACK,sessionId,last,hash.equals("0".repeat(64))?"1".repeat(64):"0".repeat(64),""));
                check(batchFlights.size()==92,"wrong content cannot release another task");
                BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.FALLBACK,sessionId,last,hash,""));
                check(flights.size()==91&&airFlights.size()==91,"fallback releases its air credit");
                check(batchFlights.size()==91,"fallback also releases its batch air credit");
                // Clear test-only fallback so the live chest guard below is checked directly.
                ((Set<?>)field(session.getClass(),session,"nativeFallback")).clear();
                var palette=h.getLevel().getChunk(section.x(),section.z()).getSection(h.getLevel().getSectionIndex(section.minBlockY())).getStates();
                var owned=BuildingBulkSection.uniform(BuildingSceneService.bulkLayers(actor,section),palette,section);
                check(owned!=null&&owned.managed()&&owned.block().equals("minecraft:air"),"constant building air owns its complete mask");
                var nativeAir=new net.minecraft.world.level.chunk.PalettedContainer<net.minecraft.world.level.block.state.BlockState>(net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY,Blocks.AIR.defaultBlockState(),net.minecraft.world.level.chunk.PalettedContainer.Strategy.SECTION_STATES);
                var restored=BuildingBulkSection.uniform(List.of(),nativeAir,section);
                check(restored!=null&&!restored.managed()&&!restored.equals(owned),"identical state with native ownership is a different cache key");
                nativeAir.set(1,2,3,Blocks.STONE.defaultBlockState());check(BuildingBulkSection.uniform(List.of(),nativeAir,section)==null,"one native exception rejects constant restore");
                h.getLevel().setBlock(origin,Blocks.CHEST.defaultBlockState(),3);
                check(BuildingCacheServer.useBulk(actor,section,mask)==BuildingCacheServer.ComposeResult.UNUSED,"cached content cannot bypass current native container protection");
                check(BuildingCacheServer.useBulk(actor,section,sparse,true,true)==BuildingCacheServer.ComposeResult.UNUSED,"large sparse batch keeps the live container guard too");
                h.getLevel().setBlock(origin,Blocks.AIR.defaultBlockState(),3);h.succeed();
            }catch(Exception e){throw new RuntimeException(e);}finally{cleanup.run();}});
            h.runAtTickTime(190,cleanup);
        }catch(Throwable error){cleanup.run();throw error;}
    }

    @GameTest(template="empty",batch="bulk",timeoutTicks=300)
    public static void dense_snapshot_restores_native_cells_and_rechecks_changes(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var actor=new ExternalEditorGameTests.Actor(h.getLevel());actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var unregister=ExternalEditorGameTests.onlineForTest(server,actor);var closed=new java.util.concurrent.atomic.AtomicBoolean();
        Runnable cleanup=()->{if(closed.compareAndSet(false,true)){unregister.run();actor.discard();BuildingSceneService.start(server,root);}};
        try{
            BuildingSceneService.start(server,root.resolve("bulk-qa-"+UUID.randomUUID()));
            var store=(BuildingSceneStore)field(BuildingSceneService.class,null,"store");
            var section=SectionPos.of(h.absolutePos(new BlockPos(2,48,2)));var origin=section.origin();
            var chunk=h.getLevel().getChunk(section.x(),section.z());
            var box=new BuildingScene.Box(new BuildingScene.Pos(origin.getX(),origin.getY(),origin.getZ()),new BuildingScene.Pos(origin.getX()+7,origin.getY()+15,origin.getZ()+15));
            String id=UUID.randomUUID().toString();
            var config=new BuildingScene.Config(id,"bulk",h.getLevel().dimension().location().toString(),box,1,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
            var data=BuildingScene.Recording.empty(config).edit("base",new BuildingScene.Pos(origin.getX()+1,origin.getY()+2,origin.getZ()+3),"minecraft:air","minecraft:glass");
            store.record(data,0);store.publish(id,1);BuildingSceneService.refresh(actor);
            // Observe the blank domain explicitly, matching a real tracked chunk.
            var source=data.projectionSlices("base",List.of(new BuildingScene.Pos(section.x(),section.y(),section.z()))).values().iterator().next();
            var palette=chunk.getSection(h.getLevel().getSectionIndex(section.minBlockY())).getStates();
            var captured=palette.copy();
            var prepared=BuildingBulkSection.prepare(List.of(source),captured,section);var decoded=BuildingCacheBlob.decode(prepared.bytes());
            checkInputsMatch(prepared,BuildingBulkSection.authorizedInputs(List.of(source),captured,section));
            var hiddenPos=new BuildingScene.Pos(origin.getX()+1,origin.getY()+2,origin.getZ()+3);
            var secret=Map.of(hiddenPos.key(),new BuildingScene.Cell("minecraft:diamond_block"));
            var below=new BuildingScene.ProjectionSlice(secret,secret,secret,source.firstBox(),source.firstBox(),true,false,false);
            var stacked=List.of(source,below);
            var disclosed=BuildingBulkSection.authorizedInputs(stacked,captured,section);
            checkInputsMatch(BuildingBulkSection.prepare(stacked,captured,section),disclosed);
            check(!disclosed.palette().contains("minecraft:diamond_block")&&
                    !new String(disclosed.bytes(),java.nio.charset.StandardCharsets.ISO_8859_1).contains("minecraft:diamond_block"),
                    "a lower layer hidden by the higher card cannot be retrieved from the input file");
            check(decoded.cellCount()==4096,"dense packet includes native restoration");
            check(decoded.managed((1<<8)|(3<<4)|2)&&decoded.state((1<<8)|(3<<4)|2).equals("minecraft:glass"),"recorded cell retained");
            check(decoded.managed(0)&&decoded.state(0).equals("minecraft:air"),"implicit air remains authoritative");
            check(!decoded.managed(4095),"outside coverage does not gain ownership");
            var outside=origin.offset(15,15,15);h.getLevel().setBlock(outside,Blocks.GOLD_BLOCK.defaultBlockState(),3);
            check(!BuildingBulkSection.nativeMatches(captured,palette,prepared.managed()),"native changes after snapshot reject stale restoration");
            var full=new BitSet(4096);full.set(0,4096);
            check(BuildingBulkSection.nativeMatches(captured,palette,full),"fully covered cells do not depend on native values");
            var nativeOnly=BuildingBulkSection.prepare(List.of(),palette.copy(),section);
            check(BuildingCacheBlob.decode(nativeOnly.bytes()).state(4095).equals("minecraft:gold_block")&&nativeOnly.managed().isEmpty(),"leaving coverage restores exact native palette");
            var session=((Map<?,?>)field(BuildingCacheServer.class,null,"sessions")).get(actor.getUUID());var sessionId=(UUID)field(session.getClass(),session,"id");
            BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.READY,sessionId,0,BuildingCacheRequest.BULK_WINDOW,""));
            var tiny=new BitSet(4096);tiny.set(3);
            check(BuildingCacheServer.useBulk(actor,section,tiny)==BuildingCacheServer.ComposeResult.UNUSED,"tiny edit retains native route");
            @SuppressWarnings("unchecked") var watching=(Map<UUID,Set<Long>>)field(BuildingSceneService.class,null,"watching");
            watching.put(actor.getUUID(),new HashSet<>(Set.of(net.minecraft.world.level.ChunkPos.asLong(section.x(),section.z()))));
            BuildingSceneService.refresh(actor);
            var view=((Map<?,?>)field(BuildingSceneService.class,null,"views")).get(actor.getUUID());
            ((BuildingPendingSet)field(view.getClass(),view,"pending")).addSection(section);
            check(BuildingCacheServer.useBulk(actor,section,full)==BuildingCacheServer.ComposeResult.PREPARING,"cold dense section queues background work");
            @SuppressWarnings("unchecked") var flights=(NavigableSet<Long>)field(session.getClass(),session,"bulkInFlight");
            h.startSequence().thenWaitUntil(()->check(!flights.isEmpty(),"waiting for real send queue to apply the versioned dense snapshot")).thenExecute(()->{try{
                long last=flights.last();
                var used=((BuildingUseHistory<?>)field(session.getClass(),session,"used")).get(last);
                check(used!=null,"snapshot has tracked fallback identity");
                var hash=(String)field(used.getClass(),used,"hash");
                var outgoing=(Map<?,?>)field(session.getClass(),session,"outgoing");
                var need=new BuildingCacheRequest(BuildingCacheRequest.NEED,sessionId,0,hash,"");
                BuildingCacheServer.request(actor,need);
                check(outgoing.containsKey(hash),"current authorized view can request the source");
                // Change only the view epoch: the same scene owner can select a new phase.
                var revision=view.getClass().getDeclaredField("renderRevision");revision.setAccessible(true);
                long originalRevision=revision.getLong(view);
                try{
                    revision.setLong(view,originalRevision+1);
                    BuildingCacheServer.tick();
                    check(!outgoing.containsKey(hash),"a queued source expires when the view changes");
                    BuildingCacheServer.request(actor,need);
                    check(!outgoing.containsKey(hash),"an expired offer cannot schedule a new transfer");
                }finally{revision.setLong(view,originalRevision);}
                BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.READY,sessionId,last,BuildingCacheRequest.BULK_WINDOW,""));
                check(flights.isEmpty(),"completed watermark releases the send window");
                BuildingCacheServer.request(actor,new BuildingCacheRequest(BuildingCacheRequest.FALLBACK,sessionId,last,hash,""));
                check(BuildingCacheServer.useBulk(actor,section,full)==BuildingCacheServer.ComposeResult.UNUSED,"failed bulk must repair natively, not loop");
                h.getLevel().setBlock(origin,Blocks.CHEST.defaultBlockState(),3);
                check(!BuildingSceneService.cacheSectionSafe(actor,section),"native container keeps authority");
                h.getLevel().setBlock(origin,Blocks.AIR.defaultBlockState(),3);h.getLevel().setBlock(outside,Blocks.AIR.defaultBlockState(),3);
                RealityMod.LOGGER.info("BUILDING_BULK_PASS dense cold preparation; partial/native recovery; stale-native rejection; tiny edit and chest guards; fallback identity");h.succeed();
            }catch(Exception e){throw new RuntimeException(e);}finally{cleanup.run();}});
            h.runAtTickTime(290,cleanup);
        }catch(Throwable error){cleanup.run();throw error;}
    }
}

package com.reality.neoforge.creator.building;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("reality_building_watch_qa")
@PrefixGameTestTemplate(false)
public final class BuildingWatchGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}

    private static Object field(Object target,String name)throws ReflectiveOperationException{
        var field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);
    }
    private static Object view(ServerPlayer player)throws ReflectiveOperationException{
        var field=BuildingSceneService.class.getDeclaredField("views");field.setAccessible(true);
        return ((Map<?,?>)field.get(null)).get(player.getUUID());
    }
    private static int builds(ServerPlayer player)throws ReflectiveOperationException{return (int)field(view(player),"fullBuilds");}
    @SuppressWarnings("unchecked")
    private static Map<Long,BuildingPendingSet> chunks(ServerPlayer player)throws ReflectiveOperationException{
        return (Map<Long,BuildingPendingSet>)field(view(player),"chunks");
    }
    private static void tick(ServerPlayer player){BuildingSceneService.tick(new ServerTickEvent.Post(()->true,player.server));}

    @GameTest(template="empty",timeoutTicks=1000)
    public static void distance32_watch_burst_uses_one_projection_and_exact_boundary_masks(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();
        var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var editor=new ExternalEditorGameTests.Actor(level);editor.admin=true;editor.setGameMode(GameType.CREATIVE);
        var viewer=new ExternalEditorGameTests.Actor(level);viewer.admin=true;viewer.setGameMode(GameType.CREATIVE);
        var offline=ExternalEditorGameTests.onlineForTest(server,editor,viewer);
        var id=UUID.randomUUID().toString();
        var box=new BuildingScene.Box(new BuildingScene.Pos(-282,4,-267),new BuildingScene.Pos(375,246,319));
        var config=new BuildingScene.Config(id,"32-distance blank range",level.dimension().location().toString(),box,0,
                List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var document=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
        try{
            BuildingSceneService.start(server,root.resolve("watch32-"+id));
            editor.setPos(46,110,26);viewer.setPos(46,110,26);
            BuildingAxiomGameTests.act(editor,"record",id,document);
            int initialBuilds=builds(editor);
            var boundary=new ChunkPos(-18,-17);
            var events=new ArrayList<ChunkWatchEvent.Sent>();
            // Construct real vanilla columns and real Sent events without loading
            // thousands of world chunks or sending packets to a real client.
            for(int x=-32;x<=32;x++)for(int z=-32;z<=32;z++){
                events.add(new ChunkWatchEvent.Sent(editor,new LevelChunk(level,new ChunkPos(x,z)),level));
            }
            long start=System.nanoTime();
            for(var event:events)BuildingSceneService.sent(event);
            long sentNanos=System.nanoTime()-start;
            check(builds(editor)==initialBuilds,"4225 Sent callbacks must not rebuild individual projections");
            BuildingSceneService.unwatch(new ChunkWatchEvent.UnWatch(editor,boundary,level));
            check(BuildingSceneService.visual(editor,new BlockPos(-282,4,-267),Blocks.STONE.defaultBlockState()).isAir(),
                    "declared card remains available before deferred watch reconciliation");
            start=System.nanoTime();tick(editor);long refreshNanos=System.nanoTime()-start;
            check(builds(editor)==initialBuilds+1,"watch burst is composed once");
            var indexed=chunks(editor);
            var columnSnapshot=(java.util.Set<?>)field(view(editor),"columns");
            int snapshotSize=columnSnapshot.size();
            try{columnSnapshot.clear();throw new AssertionError("Observed column snapshot must be read-only");}
            catch(UnsupportedOperationException expected){}
            check(!indexed.containsKey(boundary.toLong()),"UnWatch in the same tick removes the pending column");
            long volume=indexed.values().stream().mapToLong(BuildingPendingSet::size).sum();
            check(volume==box.volume()-26730,"large partial-edge cuboid has exact coordinate coverage");
            var pending=(BuildingPendingSet)field(view(editor),"pending");
            check(pending.size()<volume,"first watch tick sends pending coverage even after expensive projection preparation");
            check(indexed.get(ChunkPos.asLong(0,0)).size()==256*243,"interior column has exact vertical clipping");
            BuildingSceneService.refresh(viewer);
            check(BuildingSceneService.visual(viewer,new BlockPos(0,64,0),Blocks.STONE.defaultBlockState()).is(Blocks.STONE),
                    "another viewer does not receive the personal draft");
            var boundaryEvent=new ChunkWatchEvent.Sent(editor,new LevelChunk(level,boundary),level);
            BuildingSceneService.sent(boundaryEvent);tick(editor);
            check(columnSnapshot.size()==snapshotSize&&!columnSnapshot.contains(boundary.toLong()),
                    "later watch events must not mutate a previous column snapshot/cache key");
            var edge=chunks(editor).get(boundary.toLong());
            check(edge.size()==26730&&edge.contains(new BlockPos(-282,4,-267))&&edge.contains(new BlockPos(-273,246,-257)),"new edge column is populated");
            check(!edge.contains(new BlockPos(-283,4,-267))&&!edge.contains(new BlockPos(-282,3,-267))&&!edge.contains(new BlockPos(-282,247,-267)),"outside edge and vertical bounds stay excluded");
            var independent=new BuildingPendingSet();independent.addAll(edge);independent.pollFirst();
            check(edge.size()==26730,"consuming another queue cannot mutate shared masks");
            var deltaEvents=events.stream().filter(event->event.getPos().x>=4&&event.getPos().x<12&&event.getPos().z>=4&&event.getPos().z<12).toList();
            for(int round=1;round<=3;round++){
                for(var event:deltaEvents)BuildingSceneService.unwatch(new ChunkWatchEvent.UnWatch(editor,event.getPos(),level));
                tick(editor);
                int before=builds(editor);
                // Controlled old callback schedule, using the same current mask
                // implementation, isolates refresh-per-event scheduling overhead.
                start=System.nanoTime();
                for(int index=0;index<32;index++){BuildingSceneService.sent(deltaEvents.get(index));BuildingSceneService.refresh(editor);}
                long previousNanos=System.nanoTime()-start;
                check(builds(editor)==before+32,"old schedule reconstructs for every added column");
                tick(editor);before=builds(editor);start=System.nanoTime();
                for(int index=32;index<64;index++)BuildingSceneService.sent(deltaEvents.get(index));
                tick(editor);long coalescedNanos=System.nanoTime()-start;
                check(builds(editor)==before+1,"new schedule reconstructs once for 32 columns");
                RealityMod.LOGGER.info("BUILDING_WATCH_SCHEDULE round={} old_ms={} coalesced_ms={} old_builds=32 coalesced_builds=1",round,previousNanos/1e6,coalescedNanos/1e6);
            }
            int stable=builds(editor);for(var event:events)BuildingSceneService.sent(event);tick(editor);
            check(builds(editor)==stable,"repeat Sent callbacks reuse an unchanged projection");
            check(chunks(editor).values().stream().mapToLong(BuildingPendingSet::size).sum()==box.volume(),"all columns restored after repeated events");
            BuildingSceneService.sent(boundaryEvent);
            BuildingSceneService.logout(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(editor));
            tick(viewer);check(view(editor)==null||chunks(editor).isEmpty(),"logout discards deferred personal projection");
            RealityMod.LOGGER.info("BUILDING_WATCH32_PASS events=4225 covered_cells={} sent_ms={} first_tick_ms={} boundary=26730 personal_isolation=true",box.volume(),sentNanos/1e6,refreshNanos/1e6);
            helper.succeed();
        }finally{offline.run();editor.discard();viewer.discard();BuildingSceneService.start(server,root);}
    }
}

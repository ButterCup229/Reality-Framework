package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.lang.management.ManagementFactory;
import java.util.*;

/** Five 180x45x80, multi-deck hollow cards. Size comes from the local ship delivery report, not a copy of its contents. */
@GameTestHolder("reality_building_upload_qa") @PrefixGameTestTemplate(false)
public final class BuildingUploadGameTests {
    private static JsonObject request(String op,String id,long revision){var r=new JsonObject();r.addProperty("operation",op);r.addProperty("sceneId",id);r.addProperty("expectedRevision",revision);r.addProperty("cardId","base");return r;}
    @GameTest(template="empty",timeoutTicks=200000)
    public static void five_ship_sized_cards_upload_and_small_edit(GameTestHelper h)throws Exception{
        var server=h.getLevel().getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-upload-stress-"+UUID.randomUUID());
        var p=new ExternalEditorGameTests.Actor(h.getLevel());p.admin=true;p.setGameMode(GameType.CREATIVE);var offline=ExternalEditorGameTests.onlineForTest(server,p);
        var thread=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();thread.setThreadAllocatedMemoryEnabled(true);
        var closed=new java.util.concurrent.atomic.AtomicBoolean();Runnable cleanup=()->{if(closed.compareAndSet(false,true)){offline.run();p.discard();BuildingSceneService.start(server,root);}};
        try{
            var box=new BuildingScene.Box(new BuildingScene.Pos(0,80,0),new BuildingScene.Pos(179,124,79));var phases=new ArrayList<BuildingScene.Phase>();var checks=new ArrayList<BuildingScene.Check>();var links=new ArrayList<BuildingScene.Link>();
            for(int i=1;i<5;i++){String id=UUID.randomUUID().toString(),c=UUID.randomUUID().toString();phases.add(new BuildingScene.Phase(id,"飞船"+i,i,"all",List.of(),box,true));checks.add(new BuildingScene.Check(c,"年份"+i,i,"all",List.of(new BuildingScene.Condition("world","shipstress:year","==",i))));links.add(new BuildingScene.Link(UUID.randomUUID().toString(),"root",c));links.add(new BuildingScene.Link(UUID.randomUUID().toString(),c,id));}
            var config=new BuildingScene.Config(UUID.randomUUID().toString(),"五卡飞船压力","minecraft:overworld",box,0,phases,new BuildingScene.Flow(checks,links),true);String id=config.id();
            var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"shipstress:year\",\"domain\":\"world\",\"name\":\"年份\",\"initial\":0}],\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
            var air=new BuildingScene.Cell("minecraft:air");var blocks=new BuildingScene.Cell[]{new BuildingScene.Cell("minecraft:stone"),new BuildingScene.Cell("minecraft:white_concrete"),new BuildingScene.Cell("minecraft:gray_concrete"),new BuildingScene.Cell("minecraft:glass"),new BuildingScene.Cell("minecraft:iron_block")};
            var actual=new HashMap<String,BuildingScene.Cell>();var cells=new HashMap<String,BuildingScene.Cell>();var solid=new HashSet<String>();
            for(int x=0;x<180;x++)for(int y=0;y<45;y++)for(int z=0;z<80;z++){String key=new BuildingScene.Pos(x,y+80,z).key();actual.put(key,air);boolean wall=x==0||x==179||z==0||z==79||y%8==0||y==44||x%30==0&&z%16>2;cells.put(key,wall?blocks[0]:air);if(wall)solid.add(key);}
            var data=BuildingScene.Recording.empty(config).capture("base",actual,cells).markInitialized("base");for(int i=0;i<4;i++){var block=blocks[i+1];cells.replaceAll((k,v)->solid.contains(k)?block:air);data=data.capture(phases.get(i).id(),actual,cells).markInitialized(phases.get(i).id());}
            RealityMod.LOGGER.info("BUILDING_SHIP_FIXTURE dimensions=180x45x80 cards=5 cells_per_card=648000 stored_card_cells=3240000 non_air_per_card={}",solid.size());
            BuildingSceneService.start(server,isolated);var field=BuildingSceneService.class.getDeclaredField("store");field.setAccessible(true);var store=(BuildingSceneStore)field.get(null);store.record(data,0);
            mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());ExternalVariableService.execute(p,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());mod.getHolderBridge().ofLevel(h.getLevel()).set(com.reality.core.id.VariableId.parse("shipstress:year"),0);
            long[] started={0},pollMax={0};int[] tick={0};var sequence=h.startSequence();
            for(int stage=0;stage<4;stage++){final int index=stage;String name=new String[]{"initial_dirty","unchanged","single_cell_dirty","unchanged_again"}[stage];
                sequence.thenExecute(()->{try{
                    if(index==2){BuildingSceneService.execute(p,request("record",id,store.get(id).revision()),doc);h.getLevel().getChunk(0,0);BuildingSceneService.record(p,new BlockPos(1,81,1),Blocks.GOLD_BLOCK.defaultBlockState());}
                    long allocated=thread.getThreadAllocatedBytes(Thread.currentThread().threadId());started[0]=System.nanoTime();tick[0]=server.getTickCount();pollMax[0]=0;
                    var response=BuildingSceneService.execute(p,request("publish",id,store.get(id).revision()),doc);
                    RealityMod.LOGGER.info("BUILDING_SHIP_UPLOAD stage={} request_ms={} allocated_MiB={} save_pending={} upload_pending={}",name,(System.nanoTime()-started[0])/1e6,(thread.getThreadAllocatedBytes(Thread.currentThread().threadId())-allocated)/1048576d,store.hasPendingWrites(),response.has("upload"));
                }catch(Exception e){cleanup.run();throw new RuntimeException(e);}});
                sequence.thenWaitUntil(()->{try{long begin=System.nanoTime();var response=BuildingSceneService.execute(p,request("read",id,0),null);pollMax[0]=Math.max(pollMax[0],System.nanoTime()-begin);if(response.has("upload")){Thread.sleep(5);throw new GameTestAssertException("publication still pending");}if(response.get("saveError").getAsBoolean())throw new IllegalStateException(response.toString());}catch(GameTestAssertException e){throw e;}catch(Exception e){cleanup.run();throw new RuntimeException(e);}});
                sequence.thenExecute(()->{if(store.get(id).draft()!=store.get(id).published())throw new GameTestAssertException("upload must commit exact snapshot");RealityMod.LOGGER.info("BUILDING_SHIP_UPLOAD_COMPLETE stage={} wall_ms={} server_ticks_advanced={} max_poll_ms={}",name,(System.nanoTime()-started[0])/1e6,server.getTickCount()-tick[0],pollMax[0]/1e6);}).thenIdle(2);
            }
            sequence.thenExecute(()->{try{try(var disk=new BuildingSceneStore(isolated)){if(!disk.get(id).equals(store.get(id)))throw new GameTestAssertException("five-card upload roundtrip");}RealityMod.LOGGER.info("BUILDING_SHIP_UPLOAD_PASS five 3D cards, single-cell changed snapshot and disk roundtrip");}catch(Exception e){throw new RuntimeException(e);}finally{cleanup.run();}}).thenSucceed();
            h.runAtTickTime(199990,cleanup);
        }catch(Exception e){cleanup.run();throw e;}
    }
}

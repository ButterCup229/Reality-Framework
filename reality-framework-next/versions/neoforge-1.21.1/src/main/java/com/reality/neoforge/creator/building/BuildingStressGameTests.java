package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.variables.ExternalVariableService;

import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.network.creator.BuildingSceneLightPayload;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.*;
import java.lang.management.ManagementFactory;
import java.lang.reflect.*;
import java.nio.file.Path;
import java.util.*;

/** Dedicated, disposable GameTest process. Fake connections do not measure a GPU or a real WAN. */
@GameTestHolder("reality_building_stress_qa") @PrefixGameTestTemplate(false)
public final class BuildingStressGameTests {
    private static final VariableId VALUE=VariableId.parse("buildingstress:view");
    private static final BlockPos ORIGIN=new BlockPos(0,80,0);
    private static final BuildingScene.Cell AIR=new BuildingScene.Cell("minecraft:air"),STONE=new BuildingScene.Cell("minecraft:stone"),GLASS=new BuildingScene.Cell("minecraft:glass");
    private static final com.sun.management.ThreadMXBean THREADS=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
    private static void check(boolean ok,String message){if(!ok)throw new GameTestAssertException(message);}
    private static BuildingScene.Pos point(BlockPos p){return new BuildingScene.Pos(p.getX(),p.getY(),p.getZ());}
    private static Object field(Class<?> type,Object owner,String name)throws Exception{var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    @SuppressWarnings("unchecked") private static Object view(ServerPlayer p)throws Exception{return ((Map<UUID,?>)field(BuildingSceneService.class,null,"views")).get(p.getUUID());}
    @SuppressWarnings("unchecked") private static Set<BlockPos> pending(ServerPlayer p)throws Exception{var v=view(p);return (Set<BlockPos>)field(v.getClass(),v,"pending");}
    private static void report(String mode,int cells,int players,long[] samples,long allocated){
        Arrays.sort(samples);RealityMod.LOGGER.info(String.format(Locale.ROOT,"BUILDING_SERVER_STRESS mode=%s cells=%d players=%d n=%d p50_ms=%.3f p95_ms=%.3f max_ms=%.3f allocated_KiB_per_op=%.1f",mode,cells,players,samples.length,samples[samples.length/2]/1e6,samples[(int)Math.ceil(samples.length*.95)-1]/1e6,samples[samples.length-1]/1e6,allocated/(1024d*samples.length)));
    }
    private static long allocated(){return THREADS.getThreadAllocatedBytes(Thread.currentThread().threadId());}
    private static JsonObject request(String op,String id,long revision){var r=new JsonObject();r.addProperty("operation",op);r.addProperty("sceneId",id);r.addProperty("expectedRevision",revision);r.addProperty("cardId","base");return r;}
    private static JsonObject document(BuildingScene.Config config){var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"buildingstress:view\",\"domain\":\"player\",\"name\":\"压测视图\",\"initial\":0}],\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));return doc;}
    private static BuildingScene.Recording seed(int width){
        var box=new BuildingScene.Box(point(ORIGIN),point(ORIGIN.offset(width-1,63,width-1)));
        var phases=new ArrayList<BuildingScene.Phase>();var checks=new ArrayList<BuildingScene.Check>();var links=new ArrayList<BuildingScene.Link>();
        for(int i=1;i<=3;i++){String phase=UUID.randomUUID().toString(),test=UUID.randomUUID().toString();phases.add(new BuildingScene.Phase(phase,"状态"+i,i,"all",List.of(),box,i!=1));checks.add(new BuildingScene.Check(test,"检查"+i,i,"all",List.of(new BuildingScene.Condition("player",VALUE.toString(),"==",i))));links.add(new BuildingScene.Link(UUID.randomUUID().toString(),"root",test));links.add(new BuildingScene.Link(UUID.randomUUID().toString(),test,phase));}
        var config=new BuildingScene.Config(UUID.randomUUID().toString(),"建筑压力","minecraft:overworld",box,0,phases,new BuildingScene.Flow(checks,links),true);
        var actual=new HashMap<String,BuildingScene.Cell>();var cells=new HashMap<String,BuildingScene.Cell>();
        for(int x=0;x<width;x++)for(int y=0;y<64;y++)for(int z=0;z<width;z++){String key=point(ORIGIN.offset(x,y,z)).key();actual.put(key,AIR);cells.put(key,STONE);}
        var r=BuildingScene.Recording.empty(config).capture("base",actual,cells).markInitialized("base");
        var local=new HashMap<String,BuildingScene.Cell>();var localActual=new HashMap<String,BuildingScene.Cell>();
        for(int x=0;x<4;x++)for(int y=0;y<4;y++)for(int z=0;z<4;z++){String key=point(ORIGIN.offset(x,y,z)).key();local.put(key,GLASS);localActual.put(key,AIR);}
        r=r.capture(phases.get(0).id(),localActual,local).markInitialized(phases.get(0).id());cells.replaceAll((k,v)->GLASS);
        return r.capture(phases.get(1).id(),actual,cells).markInitialized(phases.get(1).id()).markInitialized(phases.get(2).id());
    }
    @GameTest(template="empty",timeoutTicks=1200)
    public static void building_local_edit_multiplayer_and_switch_pressure(GameTestHelper h)throws Exception{
        THREADS.setThreadAllocatedMemoryEnabled(true);
        var server=h.getLevel().getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        // One case per server task; setup/loading is excluded from hot-path latency samples.
        var sequence=h.startSequence();
        for(int[] size:new int[][]{{16,1},{32,1},{32,8},{32,16},{64,1},{64,8}}){
            sequence.thenExecute(()->{try{run(h,root,size[0],size[1]);}catch(Exception e){throw new RuntimeException(e);}}).thenIdle(2);
        }
        sequence.thenExecute(()->RealityMod.LOGGER.info("BUILDING_SERVER_STRESS_PASS local edits, no-op, multi-view isolation, switch queues, payload bodies, durability, removal and native inventory")).thenSucceed();
    }
    private static void run(GameTestHelper h,Path root,int width,int playerCount)throws Exception{
        var server=h.getLevel().getServer();var level=h.getLevel();var mod=RealityMod.getInstance();int cells=width*width*64;
        var isolated=root.resolve("building-stress-"+cells+"-"+playerCount+"-"+UUID.randomUUID());
        var actors=new ExternalEditorGameTests.Actor[playerCount];for(int i=0;i<playerCount;i++){actors[i]=new ExternalEditorGameTests.Actor(level);actors[i].admin=i==0;actors[i].setGameMode(GameType.CREATIVE);actors[i].setPos(8,150,8);mod.getPlayerStateManager().getPlayerStateService().getOrCreate(actors[i].getUUID());}
        var offline=ExternalEditorGameTests.onlineForTest(server,actors);var primary=actors[0];
        var recording=seed(width);String id=recording.config().id();var doc=document(recording.config());
        try{
            BuildingSceneService.stop();try(var store=new BuildingSceneStore(isolated)){store.publish(recording,0);}
            BuildingSceneService.start(server,isolated);ExternalVariableService.execute(primary,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());
            @SuppressWarnings("unchecked") var watching=(Map<UUID,Set<Long>>)field(BuildingSceneService.class,null,"watching");
            var watched=new HashSet<Long>();for(int x=0;x<width;x+=16)for(int z=0;z<width;z+=16)watched.add(ChunkPos.asLong(x>>4,z>>4));for(var p:actors)watching.put(p.getUUID(),new HashSet<>(watched));
            for(int x=0;x<width;x+=16)for(int z=0;z<width;z+=16)level.getChunk(x>>4,z>>4);
            var real=level.getBlockState(ORIGIN);var chestPos=ORIGIN.above(20);level.setBlockAndUpdate(chestPos,Blocks.CHEST.defaultBlockState());var chest=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(chestPos);chest.setItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND,7));
            for(var p:actors){mod.getHolderBridge().ofPlayer(p).set(VALUE,0);BuildingSceneService.refresh(p);pending(p).clear();}
            // Same coordinates, independent normal-player values. No administrator overrides for observers.
            for(int i=1;i<actors.length;i++){mod.getHolderBridge().ofPlayer(actors[i]).set(VALUE,i%2==0?0:2);BuildingSceneService.refresh(actors[i]);pending(actors[i]).clear();}
            BuildingSceneService.execute(primary,request("record",id,1),doc);pending(primary).clear();int builds=BuildingSceneService.fullBuilds(primary);
            for(int i=0;i<200;i++)BuildingSceneService.record(primary,ORIGIN,(i&1)==0?Blocks.GOLD_BLOCK.defaultBlockState():Blocks.STONE.defaultBlockState());for(var p:actors)pending(p).clear();
            for(String mode:List.of("single","local_64","boundary_8","noop")){
                var edits=new LinkedHashMap<BlockPos,BuildingScene.Cell>();
                if(mode.equals("single")||mode.equals("noop"))edits.put(ORIGIN,STONE);
                else {int from=mode.equals("local_64")?4:15,n=mode.equals("local_64")?4:2;for(int x=from;x<from+n;x++)for(int y=from;y<from+n;y++)for(int z=from;z<from+n;z++)edits.put(ORIGIN.offset(x,y,z),STONE);}
                // Boundary fixture needs width >= 32; the 16-wide fixture is a one-chunk warmup only.
                if(mode.equals("boundary_8")&&width<32)continue;
                long[] times=new long[300];long allocation=allocated();
                for(int i=0;i<times.length;i++){var cell=mode.equals("noop")?STONE:(i&1)==0?STONE:GLASS;edits.replaceAll((k,v)->cell);long begin=System.nanoTime();BuildingSceneService.recordCells(primary,edits);times[i]=System.nanoTime()-begin;}
                report("edit_"+mode,cells,playerCount,times,allocated()-allocation);
                check(BuildingSceneService.fullBuilds(primary)==builds,"local edits must not rebuild entire view");check(pending(primary).size()<=edits.size(),"only local edited coordinates queued");pending(primary).clear();
                for(int i=1;i<actors.length;i++){check(pending(actors[i]).size()<=edits.size(),"live application only sends edited coordinates to matching viewers");check(i%2==0?BuildingSceneService.visual(actors[i],ORIGIN,real)==BuildingSceneService.visual(primary,ORIGIN,real):BuildingSceneService.visual(actors[i],ORIGIN,real).is(Blocks.GLASS),"live edits follow each viewer's selected card");pending(actors[i]).clear();}
            }
            long before=System.nanoTime();BuildingSceneService.flushPendingSaves();RealityMod.LOGGER.info("BUILDING_SERVER_FLUSH cells={} players={} barrier_ms={}",cells,playerCount,(System.nanoTime()-before)/1e6);
            var liveStore=(BuildingSceneStore)field(BuildingSceneService.class,null,"store");liveStore.recordLive(recording,liveStore.get(id).revision());
            BuildingSceneService.execute(primary,request("stop",id,0),null);for(var p:actors){mod.getHolderBridge().ofPlayer(p).set(VALUE,0);BuildingSceneService.refresh(p);pending(p).clear();}
            // All viewers switch in one server invocation: report aggregate main-thread work, not fake TPS.
            for(int target:new int[]{1,2,3}){
                long[] times=new long[8];long allocation=allocated();
                for(int i=0;i<times.length;i++){for(var p:actors)mod.getHolderBridge().ofPlayer(p).set(VALUE,(i&1)==0?target:0);long begin=System.nanoTime();for(var p:actors)BuildingSceneService.refresh(p);times[i]=System.nanoTime()-begin;for(var p:actors){check(pending(p).size()==(target==1?64:cells),"switch queue size must match changed positions");pending(p).clear();}}
                report("switch_"+(target==1?"local64":target==2?"all_glass":"all_air"),cells,playerCount,times,allocated()-allocation);
            }
            long[] idle=new long[200];long allocation=allocated();for(int i=0;i<idle.length;i++){long begin=System.nanoTime();for(var p:actors)BuildingSceneService.refresh(p);idle[i]=System.nanoTime()-begin;}report("unchanged_refresh",cells,playerCount,idle,allocated()-allocation);
            // Payload bodies are encoded with the production codecs; no TCP/compression/remote latency claimed.
            mod.getHolderBridge().ofPlayer(primary).set(VALUE,2);BuildingSceneService.refresh(primary);network(primary,width,cells);
            for(var p:actors)pending(p).clear();
            var store=(BuildingSceneStore)field(BuildingSceneService.class,null,"store");long revision=store.get(id).revision();var deletion=request("delete",id,revision);deletion.addProperty("all",true);before=System.nanoTime();var receipt=BuildingSceneService.executeAsync(primary,deletion,null);double deleteMs=(System.nanoTime()-before)/1e6;
            // Test-only barrier. Production polls on subsequent ticks; it never waits here.
            long waitStart=System.nanoTime();store.flush();BuildingSceneService.execute(primary,request("read",id,0),null);check(receipt.isDone()&&!receipt.isCompletedExceptionally(),"durable delete receipt completes after server reconciliation");double storageWaitMs=(System.nanoTime()-waitStart)/1e6;
            for(var p:actors){check(!BuildingSceneService.managed(p,ORIGIN),"deletion restores original view");check(BuildingSceneService.visual(p,ORIGIN,real).equals(real),"original block unchanged");}
            check(level.getBlockEntity(chestPos)==chest&&chest.getItem(0).getCount()==7,"native inventory unchanged through switches/deletion");
            try(var disk=new BuildingSceneStore(isolated)){check(disk.get(id)==null,"removed scene remains removed on reload");}
            RealityMod.LOGGER.info("BUILDING_SERVER_DELETE cells={} players={} request_ms={} test_only_storage_wait_ms={} heap_used_MiB={}",cells,playerCount,deleteMs,storageWaitMs,(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())/1048576);
        }finally{offline.run();for(var p:actors)p.discard();BuildingSceneService.start(server,root);}
    }
    @SuppressWarnings("unchecked") private static void network(ServerPlayer p,int width,int cells)throws Exception{
        var watching=(Map<UUID,Set<Long>>)field(BuildingSceneService.class,null,"watching");var watched=new HashSet<Long>();for(int x=0;x<width;x+=16)for(int z=0;z<width;z+=16)watched.add(ChunkPos.asLong(x>>4,z>>4));watching.put(p.getUUID(),watched);
        var sections=new HashMap<SectionPos,Map<BlockPos,BlockState>>();for(var pos:pending(p))sections.computeIfAbsent(SectionPos.of(pos),k->new LinkedHashMap<>()).put(pos,Blocks.GLASS.defaultBlockState());
        var make=BuildingSceneService.class.getDeclaredMethod("packet",Map.class);make.setAccessible(true);long bytes=0;
        for(var section:sections.values()){var buffer=new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());try{ClientboundSectionBlocksUpdatePacket.STREAM_CODEC.encode(buffer,(ClientboundSectionBlocksUpdatePacket)make.invoke(null,section));bytes+=buffer.readableBytes();}finally{buffer.release();}}
        var light=new LinkedHashMap<BlockPos,Boolean>();long lightBytes=0;for(var pos:pending(p)){light.put(pos,true);if(light.size()==BuildingSceneLightPayload.MAX_BATCH){lightBytes+=lightBytes(p,light);light.clear();}}if(!light.isEmpty())lightBytes+=lightBytes(p,light);
        var send=BuildingSceneService.class.getDeclaredMethod("sendPending",ServerPlayer.class);send.setAccessible(true);var times=new ArrayList<Long>();int maxBatch=0;
        while(!pending(p).isEmpty()){int count=pending(p).size();long begin=System.nanoTime();send.invoke(null,p);times.add(System.nanoTime()-begin);int sent=count-pending(p).size();check(sent>0&&sent<=BuildingSceneLightPayload.MAX_BATCH,"network batch must be bounded");maxBatch=Math.max(maxBatch,sent);}
        report("send_batches_one_viewer",cells,1,times.stream().mapToLong(Long::longValue).toArray(),0);
        RealityMod.LOGGER.info("BUILDING_SERVER_NETWORK cells={} payload_body_bytes={} light_body_bytes={} total_body_bytes={} batches={} max_positions_per_batch={} minimum_drain_seconds_at_20tps={}",cells,bytes,lightBytes,bytes+lightBytes,times.size(),maxBatch,times.size()/20d);
    }
    private static long lightBytes(ServerPlayer p,Map<BlockPos,Boolean> entries){var buffer=new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());try{BuildingSceneLightPayload.STREAM_CODEC.encode(buffer,new BuildingSceneLightPayload(p.level().dimension().location(),entries));return buffer.readableBytes();}finally{buffer.release();}}
}

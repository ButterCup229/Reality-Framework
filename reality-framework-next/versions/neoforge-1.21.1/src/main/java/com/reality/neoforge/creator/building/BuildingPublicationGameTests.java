package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_building_publication_qa") @PrefixGameTestTemplate(false)
public final class BuildingPublicationGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static JsonObject request(String operation,String id,long revision){var body=new JsonObject();body.addProperty("operation",operation);body.addProperty("sceneId",id);body.addProperty("expectedRevision",revision);return body;}
    private static JsonObject act(ExternalEditorGameTests.Actor actor,String op,String id,JsonObject doc)throws Exception{
        var read=BuildingSceneService.execute(actor,request("read",id,0),null);long revision=0;
        for(var value:read.getAsJsonArray("entries")){var row=value.getAsJsonObject();if(row.get("id").getAsString().equals(id))revision=row.get("revision").getAsLong();}
        var body=request(op,id,revision);if(op.equals("record"))body.addProperty("cardId","base");return BuildingSceneService.execute(actor,body,doc);
    }
    @GameTest(template="empty",timeoutTicks=20000)
    public static void asynchronous_publication_pins_only_functional_chunks(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-pin-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var unregister=ExternalEditorGameTests.onlineForTest(server,a);
        var closed=new java.util.concurrent.atomic.AtomicBoolean();Runnable cleanup=()->{if(closed.compareAndSet(false,true)){unregister.run();a.discard();BuildingSceneService.start(server,root);}};
        try{
            var pos=h.absolutePos(new BlockPos(2,2,2));level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
            var box=new BuildingScene.Box(new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ()),new BuildingScene.Pos(pos.getX()+16,pos.getY()+16,pos.getZ()+16));String id=UUID.randomUUID().toString();
            var config=new BuildingScene.Config(id,"异步功能加载",level.dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
            var original=new HashMap<String,BuildingScene.Cell>();var cells=new HashMap<String,BuildingScene.Cell>();var air=new BuildingScene.Cell("minecraft:air");
            for(int x=0;x<17;x++)for(int y=0;y<17;y++)for(int z=0;z<17;z++){String key=new BuildingScene.Pos(pos.getX()+x,pos.getY()+y,pos.getZ()+z).key();original.put(key,air);cells.put(key,air);}
            String key=new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ()).key();original.put(key,new BuildingScene.Cell("minecraft:stone"));cells.put(key,new BuildingScene.Cell("minecraft:chest"));
            var data=BuildingScene.Recording.empty(config).capture("base",original,cells).markInitialized("base");BuildingSceneService.start(server,isolated);
            var field=BuildingSceneService.class.getDeclaredField("store");field.setAccessible(true);var store=(BuildingSceneStore)field.get(null);var entry=store.record(data,0);
            var publish=BuildingSceneService.class.getDeclaredMethod("publishWithBackings",net.minecraft.server.level.ServerPlayer.class,BuildingScene.Recording.class,long.class);publish.setAccessible(true);
            check((boolean)publish.invoke(null,a,data,entry.revision()),"large publication is asynchronous");
            var jobs=BuildingSceneService.class.getDeclaredField("uploads");jobs.setAccessible(true);var upload=((Map<?,?>)jobs.get(null)).get(id);var chunks=upload.getClass().getDeclaredMethod("chunks");chunks.setAccessible(true);
            check(((Set<?>)chunks.invoke(upload)).size()==1,"pin only the one already-loaded functional chunk, not the whole range");
            h.startSequence().thenWaitUntil(()->{try{var result=BuildingSceneService.execute(a,request("read",id,0),null);if(result.has("upload")){Thread.sleep(2);throw new GameTestAssertException("waiting for durable publication");}}catch(GameTestAssertException e){throw e;}catch(Exception e){cleanup.run();throw new RuntimeException(e);}})
                .thenExecute(()->{try{check(level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity,"saved backing is installed after publication; state="+level.getBlockState(pos)+" published="+(store.get(id).published()!=null)+" enabled="+store.get(id).enabled()+" backing="+BuildingNativeBackings.of(level).installed(pos)+" positions="+BuildingNativeBackings.of(level).positions()+" status="+BuildingSceneService.execute(a,request("read",id,0),null));check(((Map<?,?>)jobs.get(null)).isEmpty(),"publication lease released after completion");act(a,"withdraw",id,null);check(level.getBlockState(pos).is(Blocks.STONE),"withdraw restores actual original stone, never guessed air");check((boolean)publish.invoke(null,a,data,store.get(id).revision()),"reapply starts pending");BuildingSceneService.stop();check(level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity,"shutdown completes native backing before releasing lease");BuildingSceneService.start(server,isolated);act(a,"withdraw",id,null);check(level.getBlockState(pos).is(Blocks.STONE),"restart and withdrawal still restore original");RealityMod.LOGGER.info("BUILDING_PUBLICATION_PIN_PASS bounded loaded-chunk lease, async install, release, original restoration, shutdown while applying");}catch(Exception e){throw new RuntimeException(e);}finally{cleanup.run();}}).thenSucceed();
            h.runAtTickTime(19990,cleanup);
        }catch(Exception e){cleanup.run();throw e;}
    }
}

package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;

import com.google.gson.*;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_building_axiom_qa") @PrefixGameTestTemplate(false)
public final class BuildingAxiomGameTests {
    private static void check(boolean ok,String why){if(!ok)throw new GameTestAssertException(why);}
    static JsonObject act(ServerPlayer p,String op,String id,JsonObject doc)throws Exception{
        var q=new JsonObject();q.addProperty("operation","read");long revision=0;
        for(var raw:BuildingSceneService.execute(p,q,null).getAsJsonArray("entries")){var row=raw.getAsJsonObject();if(row.get("id").getAsString().equals(id))revision=row.get("revision").getAsLong();}
        q.addProperty("operation",op);q.addProperty("sceneId",id);q.addProperty("cardId","base");q.addProperty("expectedRevision",revision);
        return BuildingSceneService.execute(p,q,doc);
    }
    static void drain(ServerPlayer p,String id){
        for(int n=0;n<160&&BuildingExternalEdits.busy(id);n++)BuildingSceneService.tick(new ServerTickEvent.Post(()->true,p.server));
        check(!BuildingExternalEdits.busy(id),"external batch must finish without an unbounded queue");
    }
    private static BuildingExternalEdits.Cursor cursor(List<Map<BlockPos,BlockState>> parts){var it=parts.iterator();return new BuildingExternalEdits.Cursor(){public boolean hasNext(){return it.hasNext();}public Map<BlockPos,BlockState> next(){return it.next();}};}
    private static BuildingExternalEdits.Cursor observedCursor(List<Map<BlockPos,BlockState>> parts,Runnable beforePart,Runnable beforeCommit){
        var iterator=parts.iterator();
        return new BuildingExternalEdits.Cursor(){
            boolean exhaustionObserved;
            public boolean hasNext(){
                boolean more=iterator.hasNext();
                if(!more&&!exhaustionObserved){exhaustionObserved=true;beforeCommit.run();}
                return more;
            }
            public Map<BlockPos,BlockState> next(){beforePart.run();return iterator.next();}
        };
    }
    @GameTest(template="empty",timeoutTicks=200)
    public static void sliced_atomic_edit_read_undo_and_cancel(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var viewer=new ExternalEditorGameTests.Actor(level);var off=ExternalEditorGameTests.onlineForTest(server,a,viewer);
        String id=UUID.randomUUID().toString();var pos=h.absolutePos(new BlockPos(2,2,2));var box=new BuildingScene.Box(new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ()),new BuildingScene.Pos(pos.getX()+2,pos.getY()+1,pos.getZ()+1));
        var cfg=new BuildingScene.Config(id,"Axiom QA",level.dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(cfg));
        try{
            BuildingSceneService.start(server,root.resolve("axiom-"+id));level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());act(a,"record",id,doc);
            if(!net.neoforged.fml.ModList.get().isLoaded("axiom")){
                a.setGameMode(GameType.SPECTATOR);BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
                check(!BuildingSceneService.externalRecording(a),"without Axiom ordinary spectator mode does not gain building editing");
                a.setGameMode(GameType.CREATIVE);act(a,"record",id,doc);
            }
            // Observe preparation boundaries directly. A tick may legitimately
            // prepare several slices while the whole batch is still private.
            int[] boundaries={0,0};
            BuildingExternalEdits.submit(a,observedCursor(List.of(Map.of(pos,Blocks.GLASS.defaultBlockState()),Map.of(pos.above(),Blocks.REDSTONE_BLOCK.defaultBlockState())),()->{
                boundaries[0]++;check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).isAir(),"consuming the next slice must not expose a partial commit");
            },()->{
                boundaries[1]++;check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).isAir(),"all prepared slices remain private until commit");
            }));
            drain(a,id);check(boundaries[0]==2&&boundaries[1]==1,"both slice boundaries and the precommit boundary were exercised");
            check(level.getBlockState(pos).is(Blocks.STONE),"original stone is never overwritten");check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GLASS),"card receives glass");
            BuildingSceneService.refresh(viewer);check(BuildingSceneService.visual(viewer,pos,level.getBlockState(pos)).is(Blocks.STONE),"draft cannot leak into another viewer");
            var chunk=level.getChunkAt(pos);int index=chunk.getSectionIndex(pos.getY());var projected=BuildingSceneService.externalSection(a,chunk,index);
            check(projected.getBlockState(pos.getX()&15,pos.getY()&15,pos.getZ()&15).is(Blocks.GLASS),"Axiom read must see card, not original");check(chunk.getSection(index).getBlockState(pos.getX()&15,pos.getY()&15,pos.getZ()&15).is(Blocks.STONE),"projection cannot mutate shared section");
            BuildingExternalEdits.submit(a,cursor(List.of(Map.of(pos,Blocks.GOLD_BLOCK.defaultBlockState()),Map.of(pos.offset(12,0,0),Blocks.GOLD_BLOCK.defaultBlockState()))));drain(a,id);
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GLASS),"out-of-range later slice rejects the whole batch");
            BuildingExternalEdits.submit(a,cursor(List.of(Map.of(pos,Blocks.AIR.defaultBlockState()))));BuildingExternalEdits.submit(a,cursor(List.of(Map.of(pos,Blocks.GLASS.defaultBlockState()))));drain(a,id);
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GLASS),"queued undo/redo keep order");
            BuildingExternalEdits.submit(a,cursor(List.of(Map.of(pos,Blocks.GOLD_BLOCK.defaultBlockState()))));act(a,"resume",id,null);drain(a,id);act(a,"record",id,doc);
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GLASS),"exiting a card cancels uncommitted work");
            boolean[] revoked={false};
            BuildingExternalEdits.submit(a,observedCursor(List.of(Map.of(pos,Blocks.GOLD_BLOCK.defaultBlockState())),()->{},()->{revoked[0]=true;a.admin=false;}));
            drain(a,id);check(revoked[0],"permission was revoked after preparation and before commit");a.admin=true;act(a,"record",id,doc);
            check(BuildingSceneService.visual(a,pos,level.getBlockState(pos)).is(Blocks.GLASS),"permission revoked after preparation cannot commit");
            BuildingSceneService.flushPendingSaves();try(var stored=new BuildingSceneStore(root.resolve("axiom-"+id))){check(stored.get(id).draft().selectedCell("base",new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ())).block().equals("minecraft:glass"),"committed edits survive save/reload");}
            // Use a fresh coordinate: the earlier redstone backing is intentionally type-protected.
            level.setBlockAndUpdate(pos.east(),Blocks.AIR.defaultBlockState());
            BuildingExternalEdits.submit(a,cursor(List.of(Map.of(pos.east(),Blocks.CHEST.defaultBlockState()))));
            for(int n=0;n<40;n++){
                BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
                var status=BuildingExternalEdits.status(a);if(status!=null&&status.get("phase").getAsString().equals("applying"))break;
            }
            check(BuildingExternalEdits.status(a)!=null&&BuildingExternalEdits.status(a).get("phase").getAsString().equals("applying"),"stop exactly after structural commit, before projection");
            BuildingSceneService.start(server,root.resolve("axiom-"+id));check(!level.getBlockState(pos.east()).is(Blocks.CHEST),"shutdown restores original after committing backing");
            act(a,"record",id,doc);check(level.getBlockState(pos.east()).is(Blocks.CHEST),"shutdown between commit and projection retains native backing for re-entry");
            RealityMod.LOGGER.info("BUILDING_AXIOM_TRANSACTION_PASS sliced commit, original isolation, viewer isolation, projected copy, atomic rejection, queued undo/redo, exit cancellation, save/reload, native backing shutdown/reentry");h.succeed();
        }finally{off.run();a.discard();viewer.discard();BuildingSceneService.start(server,root);}
    }
}

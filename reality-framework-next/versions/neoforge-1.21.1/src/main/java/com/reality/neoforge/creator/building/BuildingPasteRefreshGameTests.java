package com.reality.neoforge.creator.building;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("reality_paste_refresh_qa")
@PrefixGameTestTemplate(false)
public final class BuildingPasteRefreshGameTests {
    private static void check(boolean value,String message){
        if(!value)throw new GameTestAssertException(message);
    }

    private static BuildingPendingSet pending(ExternalEditorGameTests.Actor player)throws Exception{
        var viewsField=BuildingSceneService.class.getDeclaredField("views");
        viewsField.setAccessible(true);
        var view=((Map<?,?>)viewsField.get(null)).get(player.getUUID());
        var pendingField=view.getClass().getDeclaredField("pending");
        pendingField.setAccessible(true);
        return (BuildingPendingSet)pendingField.get(view);
    }

    @GameTest(template="empty",timeoutTicks=1000)
    public static void committed_remote_paste_precedes_background_coverage(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();
        var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var editor=new ExternalEditorGameTests.Actor(level);editor.admin=true;editor.setGameMode(GameType.CREATIVE);
        var viewer=new ExternalEditorGameTests.Actor(level);
        var offline=ExternalEditorGameTests.onlineForTest(server,editor,viewer);
        var id=UUID.randomUUID().toString();
        var origin=helper.absolutePos(new BlockPos(2,2,2));
        int firstX=(origin.getX()>>4)+32,firstZ=origin.getZ()>>4;
        var near=new BlockPos(firstX<<4,192,firstZ<<4);
        var far=near.offset(384,0,0);
        var box=new BuildingScene.Box(new BuildingScene.Pos(near.getX(),192,near.getZ()),
                new BuildingScene.Pos(far.getX()+31,207,near.getZ()+15));
        var config=new BuildingScene.Config(id,"Paste ahead of background",level.dimension().location().toString(),
                box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var document=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(new Gson().toJsonTree(config));
        try{
            BuildingSceneService.start(server,root.resolve("paste-refresh-"+id));
            editor.setPos(near.getX(),near.getY(),near.getZ());
            BuildingAxiomGameTests.act(editor,"record",id,document);
            for(int x=firstX;x<firstX+26;x++){
                BuildingSceneService.sent(new ChunkWatchEvent.Sent(editor,new LevelChunk(level,new ChunkPos(x,firstZ)),level));
            }
            BuildingSceneService.tick(new ServerTickEvent.Post(()->true,server));
            var initial=pending(editor);
            check(initial.size()>8192,"background coverage remains queued before the paste");
            var sections=new ArrayList<Map<BlockPos,BlockState>>();
            for(int dx=0;dx<2;dx++){
                var section=SectionPos.of((far.getX()>>4)+dx,12,firstZ);
                level.getChunk(section.x(),section.z());
                var cells=new LinkedHashMap<BlockPos,BlockState>();
                for(int index=0;index<4096;index++)cells.put(section.relativeToBlockPos((short)index),Blocks.GLASS.defaultBlockState());
                sections.add(cells);
            }
            var original=level.getBlockState(far);
            var cursor=sections.iterator();
            BuildingExternalEdits.submit(editor,new BuildingExternalEdits.Cursor(){
                public boolean hasNext(){return cursor.hasNext();}
                public Map<BlockPos,BlockState> next(){return cursor.next();}
            });
            for(int attempt=0;attempt<200&&BuildingExternalEdits.busy(id);attempt++)BuildingExternalEdits.tick(server);
            check(!BuildingExternalEdits.busy(id),"queued paste commits through the normal entry point");
            check(BuildingSceneService.visual(editor,far,original).is(Blocks.GLASS),"editor sees committed glass");
            check(level.getBlockState(far)==original,"paste retains the physical original block");
            check(BuildingSceneService.visual(viewer,far,original)==original,"personal edit stays isolated from another viewer");
            check(pending(editor).firstSection().x()==far.getX()>>4,"remote paste is ahead of nearby empty coverage");
            BuildingSceneService.unwatch(new ChunkWatchEvent.UnWatch(editor,new ChunkPos(firstX+1,firstZ),level));
            BuildingSceneService.refresh(editor);
            check(pending(editor).firstSection().x()==far.getX()>>4,"watch refresh retains unfinished paste priority");
            level.getChunk(firstX,firstZ);
            var nearOriginal=level.getBlockState(near);
            BuildingSceneService.record(editor,near,Blocks.DIAMOND_BLOCK.defaultBlockState());
            check(pending(editor).firstSection().equals(SectionPos.of(near)),"a new single placement advances ahead of older queued work");
            check(level.getBlockState(near)==nearOriginal,"single placement preserves its original block");
            check(BuildingSceneService.visual(viewer,near,nearOriginal)==nearOriginal,"single edit remains personal");
            for(var cells:sections)pending(editor).removeSection(SectionPos.of(cells.keySet().iterator().next()));
            check(!pending(editor).isEmpty(),"background work is preserved after edited sections finish");
            RealityMod.LOGGER.info("BUILDING_PASTE_REFRESH_PASS pasted_cells=8192 background_cells={} remote_priority=true original_preserved=true",pending(editor).size());
            helper.succeed();
        }finally{
            offline.run();editor.discard();viewer.discard();BuildingSceneService.start(server,root);
        }
    }
}

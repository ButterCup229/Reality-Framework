package com.reality.neoforge.creator.building;

import com.google.gson.JsonObject;
import com.reality.common.creator.building.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.Files;
import java.util.*;

@GameTestHolder("reality_building_background_qa") @PrefixGameTestTemplate(false)
public final class BuildingBackgroundLoadGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    @GameTest(template="empty",timeoutTicks=300)
    public static void background_keeps_original_blocks_rejects_edits_and_applies_existing_watches(GameTestHelper helper)throws Exception{
        var level=helper.getLevel();var server=level.getServer();
        var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var directory=root.resolve("background-"+UUID.randomUUID());
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var offline=ExternalEditorGameTests.onlineForTest(server,actor);
        var pos=helper.absolutePos(new BlockPos(2,2,2));var p=new BuildingScene.Pos(pos.getX(),pos.getY(),pos.getZ());
        var cfg=new BuildingScene.Config(UUID.randomUUID().toString(),"background",level.dimension().location().toString(),new BuildingScene.Box(p,p),0,List.of());
        var data=BuildingScene.Recording.empty(cfg).edit("base",p,"minecraft:stone","minecraft:glass");
        level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());actor.setPos(pos.getX(),pos.getY(),pos.getZ());
        RealityMod.getInstance().getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        try(var store=new BuildingSceneStore(directory)){store.publish(data,0);}
        var file=directory.resolve("building-scenes").resolve(cfg.id()+".json");var before=Files.readAllBytes(file);
        Runnable cleanup=()->{offline.run();actor.discard();BuildingSceneService.start(server,root);};
        try{
            BuildingSceneService.startAsync(server,directory);
            check(!BuildingSceneService.isReady(),"worker cannot publish outside server tick");
            check(BuildingSceneService.visual(actor,pos,level.getBlockState(pos)).is(Blocks.STONE),"original world shown during read");
            var request=new JsonObject();request.addProperty("operation","record");request.addProperty("sceneId",cfg.id());
            try{BuildingSceneService.execute(actor,request,null);throw new GameTestAssertException("pending edit accepted");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("后台加载"),"pending response is explicit, not empty catalog");}
            BuildingSceneService.sent(new ChunkWatchEvent.Sent(actor,level.getChunkAt(pos),level));
        }catch(Exception|Error error){cleanup.run();throw error;}
        helper.startSequence().thenWaitUntil(()->check(BuildingSceneService.isReady(),"await background catalog"))
            .thenExecute(()->{try{
                BuildingSceneService.refresh(actor);
                check(BuildingSceneService.visual(actor,pos,level.getBlockState(pos)).is(Blocks.GLASS),"published enabled selection applies automatically");
                var f=BuildingSceneService.class.getDeclaredField("watching");f.setAccessible(true);
                var watches=(Map<?,?>)f.get(null);check(((Set<?>)watches.get(actor.getUUID())).contains(net.minecraft.world.level.ChunkPos.asLong(pos)),"watch from loading phase retained");
                check(level.getBlockState(pos).is(Blocks.STONE),"real world unchanged");
                check(Arrays.equals(before,Files.readAllBytes(file)),"startup does not rewrite stored building");
                // Superseding an unadopted read must leave only the new world's catalog.
                BuildingSceneService.startAsync(server,directory);
                BuildingSceneService.startAsync(server,directory.resolve("empty-world"));
            }catch(Exception e){cleanup.run();throw new RuntimeException(e);}})
            .thenWaitUntil(()->check(BuildingSceneService.isReady(),"await new lifecycle"))
            .thenExecute(()->{try{
                BuildingSceneService.refresh(actor);
                check(BuildingSceneService.visual(actor,pos,level.getBlockState(pos)).is(Blocks.STONE),"old result cannot enter new lifecycle");
                check(Arrays.equals(before,Files.readAllBytes(file)),"cancel retains exact old manifest");
                RealityMod.LOGGER.info("BUILDING_BACKGROUND_LOAD_PASS original world, edit guard, automatic enabled projection, watched columns, cancel/restart, unchanged disk");
            }catch(Exception e){throw new RuntimeException(e);}finally{cleanup.run();}}).thenSucceed();
    }
    private BuildingBackgroundLoadGameTests(){}
}

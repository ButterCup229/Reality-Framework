package com.reality.neoforge.creator.building;

import com.google.gson.*;
import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_building_reload_qa") @PrefixGameTestTemplate(false)
public final class BuildingReloadGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static JsonObject read(ServerPlayer player)throws Exception {
        var request=new JsonObject();request.addProperty("operation","read");
        return BuildingSceneService.execute(player,request,null);
    }
    private static JsonObject request(ServerPlayer player,String id,String operation)throws Exception {
        var request=new JsonObject();request.addProperty("operation",operation);request.addProperty("sceneId",id);
        for(var raw:read(player).getAsJsonArray("entries")){
            var row=raw.getAsJsonObject();if(row.get("id").getAsString().equals(id))request.add("expectedRevision",row.get("revision"));
        }
        return request;
    }
    @GameTest(template="empty",timeoutTicks=100)
    public static void reload_preserves_switch_and_personal_edit_modes(GameTestHelper helper)throws Exception {
        var level=helper.getLevel();var server=level.getServer();
        var root=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        String id=UUID.randomUUID().toString();var directory=root.resolve("building-reload-"+id);
        var actor=new ExternalEditorGameTests.Actor(level);actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var viewer=new ExternalEditorGameTests.Actor(level);viewer.admin=true;viewer.setGameMode(GameType.CREATIVE);
        var offline=ExternalEditorGameTests.onlineForTest(server,actor,viewer);
        var position=helper.absolutePos(new BlockPos(2,2,2));
        var point=new BuildingScene.Pos(position.getX(),position.getY(),position.getZ());
        var config=new BuildingScene.Config(id,"Reload QA",level.dimension().location().toString(),new BuildingScene.Box(point,point),0,List.of(),new BuildingScene.Flow(List.of(),List.of()),true);
        var document=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"buildingScenes\":[]}}}").getAsJsonObject();
        var authored=new Gson().toJsonTree(config).getAsJsonObject();
        document.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(authored);
        var data=BuildingScene.Recording.empty(config).capture("base",Map.of(point.key(),new BuildingScene.Cell("minecraft:stone")),Map.of(point.key(),new BuildingScene.Cell("minecraft:glass"))).markInitialized("base");
        try{
            level.setBlockAndUpdate(position,Blocks.STONE.defaultBlockState());
            try(var store=new BuildingSceneStore(directory)){store.save(data,0);}
            BuildingSceneService.start(server,directory);
            try{BuildingSceneService.execute(actor,request(actor,id,"reload"),document);throw new GameTestAssertException("unapplied Reload accepted");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("先应用"),"unapplied Reload reports application prerequisite");}
            BuildingSceneService.start(server,root);
            try(var store=new BuildingSceneStore(directory)){store.publish(id,store.get(id).revision());}
            BuildingSceneService.start(server,directory);
            for(boolean enabled:List.of(true,false)){
                var toggle=request(actor,id,"enable");toggle.addProperty("enabled",enabled);BuildingSceneService.execute(actor,toggle,null);
                BuildingAxiomGameTests.act(viewer,"preview",id,document);BuildingAxiomGameTests.act(actor,"record",id,document);
                authored.addProperty("name",enabled?"Reload running":"Reload stopped");
                BuildingSceneService.execute(actor,request(actor,id,"reload"),document);
                check(read(actor).get("recording").getAsString().equals(id),"Reload retains editor card");
                check(read(viewer).get("previewScene").getAsString().equals(id),"Reload retains other viewer's locked card");
                BuildingSceneService.flushPendingSaves();
                try(var store=new BuildingSceneStore(directory)){
                    var entry=store.get(id);check(entry.enabled()==enabled,"Reload preserves run switch");
                    check(entry.published().config().name().equals(authored.get("name").getAsString()),"Reload applies current saved configuration");
                    check(entry.published().selectedCell("base",point).block().equals("minecraft:glass"),"Reload retains recorded structure");
                }
                check(level.getBlockState(position).is(Blocks.STONE),"Reload leaves original backing intact");
            }
            var stale=request(actor,id,"reload");stale.addProperty("expectedRevision",0);
            try{BuildingSceneService.execute(actor,stale,document);throw new GameTestAssertException("stale Reload accepted");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("已变化"),"stale revision rejected");}
            actor.admin=false;
            try{BuildingSceneService.execute(actor,stale,document);throw new GameTestAssertException("unprivileged Reload accepted");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("权限"),"creator permission enforced");}
            RealityMod.LOGGER.info("BUILDING_RELOAD_PASS applied prerequisite, current configuration, running/stopped switch, editor/viewer locks, preserved structure, stale revision and permission");helper.succeed();
        }finally{offline.run();actor.discard();viewer.discard();BuildingSceneService.start(server,root);}
    }
    private BuildingReloadGameTests(){}
}

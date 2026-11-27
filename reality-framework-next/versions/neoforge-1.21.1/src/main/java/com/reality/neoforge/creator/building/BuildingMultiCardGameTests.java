package com.reality.neoforge.creator.building;

import com.google.gson.*;
import com.reality.common.creator.building.*;
import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import com.reality.neoforge.creator.variables.ExternalVariableService;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder("reality_building_multi_qa") @PrefixGameTestTemplate(false)
public final class BuildingMultiCardGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static BuildingScene.Pos point(BlockPos p){return new BuildingScene.Pos(p.getX(),p.getY(),p.getZ());}
    private static BuildingScene.Link link(String from,String to){return new BuildingScene.Link(UUID.randomUUID().toString(),from,to);}
    private static JsonObject act(ExternalEditorGameTests.Actor p,String op,String id,String card,JsonObject doc)throws Exception{
        var body=new JsonObject();body.addProperty("operation","read");var status=BuildingSceneService.execute(p,body,null);body.addProperty("operation",op);body.addProperty("sceneId",id);if(card!=null)body.addProperty("cardId",card);
        for(var raw:status.getAsJsonArray("entries")){var e=raw.getAsJsonObject();if(e.get("id").getAsString().equals(id))body.add("expectedRevision",e.get("revision"));}
        return BuildingSceneService.execute(p,body,doc);
    }
    @GameTest(template="empty",batch="cross_board_priority",timeoutTicks=100)
    public static void authored_priority_is_per_card_across_boards(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();
        var original=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=original.resolve("cross-board-"+UUID.randomUUID());
        var player=new ExternalEditorGameTests.Actor(level);player.admin=true;player.setGameMode(GameType.CREATIVE);var offline=ExternalEditorGameTests.onlineForTest(server,player);
        String a=UUID.randomUUID().toString(),b=UUID.randomUUID().toString(),phase=UUID.randomUUID().toString(),test=UUID.randomUUID().toString();
        var pos=h.absolutePos(new BlockPos(1,2,1));var edge=pos.east();var box=new BuildingScene.Box(point(pos),point(edge));var dim=level.dimension().location().toString();
        var cfg=new BuildingScene.Config(a,"A",dim,box,100,List.of(new BuildingScene.Phase(phase,"子卡",10,"all",List.of(),new BuildingScene.Box(point(pos),point(pos)),false)),
                new BuildingScene.Flow(List.of(new BuildingScene.Check(test,"条件",0,"all",List.of(new BuildingScene.Condition("player","cross:hit","has",0)))),List.of(link("root",test),link(test,phase))),false);
        var other=new BuildingScene.Config(b,"B",dim,box,50,List.of(),new BuildingScene.Flow(List.of(),List.of()),false);
        var data=BuildingScene.Recording.empty(cfg).edit("base",point(pos),"minecraft:stone","minecraft:dirt").edit("base",point(edge),"minecraft:stone","minecraft:dirt")
                .edit(phase,point(pos),"minecraft:stone","minecraft:glass").markInitialized("base").markInitialized(phase);
        var alt=BuildingScene.Recording.empty(other).edit("base",point(pos),"minecraft:stone","minecraft:gold_block").edit("base",point(edge),"minecraft:stone","minecraft:gold_block").markInitialized("base");
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"cross:hit\",\"name\":\"命中\",\"domain\":\"player\",\"initial\":0}],\"buildingScenes\":[]}}}").getAsJsonObject();
        var authored=new Gson().toJsonTree(cfg).getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(authored);
        try{
            try(var store=new BuildingSceneStore(isolated)){var first=store.save(data,0);store.publish(a,first.revision());var second=store.save(alt,0);store.publish(b,second.revision());}
            BuildingSceneService.start(server,isolated);player.moveTo(pos.getCenter());mod.getPlayerStateManager().getPlayerStateService().getOrCreate(player.getUUID());
            ExternalVariableService.execute(player,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());var holder=mod.getHolderBridge().ofPlayer(player);
            holder.set(VariableId.parse("cross:hit"),0);BuildingSceneService.refresh(player);
            check(BuildingSceneService.visual(player,pos,Blocks.STONE.defaultBlockState()).is(Blocks.GOLD_BLOCK),"other board's 50 outranks the selected child 10");
            check(BuildingSceneService.visual(player,edge,Blocks.STONE.defaultBlockState()).is(Blocks.DIRT),"entry 100 still supplies its uncovered cell");
            var compiled=com.reality.common.creator.building.cache.BuildingLayerCompiler.compile(BuildingSceneService.cacheLayers(player,SectionPos.of(pos)));
            var blobs=new ArrayList<com.reality.common.creator.building.cache.BuildingCacheBlob>();for(var item:compiled.contents())blobs.add(com.reality.common.creator.building.cache.BuildingCacheBlob.decode(item.bytes()));
            var composed=com.reality.common.creator.building.cache.BuildingSectionManifest.compose(blobs);int index=(pos.getX()&15)<<8|(pos.getZ()&15)<<4|pos.getY()&15;
            check("minecraft:gold_block".equals(composed.state(index)),"client cache recipe agrees with cross-board priority");
            authored.getAsJsonArray("phases").get(0).getAsJsonObject().addProperty("priority",150);act(player,"reload",a,null,doc);
            check(BuildingSceneService.visual(player,pos,Blocks.STONE.defaultBlockState()).is(Blocks.GLASS),"raising this card alone wins over other board");
            holder.removeExplicit(VariableId.parse("cross:hit"));BuildingSceneService.refresh(player);
            check(BuildingSceneService.visual(player,pos,Blocks.STONE.defaultBlockState()).is(Blocks.DIRT),"when no condition matches the initial card returns");
            h.succeed();
        }finally{offline.run();player.discard();BuildingSceneService.start(server,original);}
    }
    @GameTest(template="empty",timeoutTicks=200)
    public static void siblings_overlay_priority_conditions_edit_resume_and_reload(GameTestHelper h)throws Exception{
        var level=h.getLevel();var server=level.getServer();var mod=RealityMod.getInstance();var root=mod.getPathProvider().resolveWorldPaths(server).dataDir();var isolated=root.resolve("building-multi-"+UUID.randomUUID());
        var a=new ExternalEditorGameTests.Actor(level);a.admin=true;a.setGameMode(GameType.CREATIVE);var b=new ExternalEditorGameTests.Actor(level);b.admin=true;b.setGameMode(GameType.CREATIVE);var unregister=ExternalEditorGameTests.onlineForTest(server,a,b);
        String id=UUID.randomUUID().toString(),big=UUID.randomUUID().toString(),ship=UUID.randomUUID().toString(),lowCheck=UUID.randomUUID().toString(),highCheck=UUID.randomUUID().toString();
        var overlap=h.absolutePos(new BlockPos(1,2,1));var outer=overlap.east(4);var backing=overlap.east(9);var box=new BuildingScene.Box(point(overlap),point(backing));
        var phases=List.of(new BuildingScene.Phase(big,"大范围",10,"all",List.of(),new BuildingScene.Box(point(overlap),point(outer)),true),new BuildingScene.Phase(ship,"单独飞船",20,"all",List.of(),new BuildingScene.Box(point(overlap),point(overlap.east())),true));
        var checks=List.of(new BuildingScene.Check(lowCheck,"大范围条件",10,"all",List.of(new BuildingScene.Condition("player","multibuild:low",">=",1))),new BuildingScene.Check(highCheck,"飞船条件",10,"all",List.of(new BuildingScene.Condition("player","multibuild:high",">=",1))));
        var cfg=new BuildingScene.Config(id,"多卡",level.dimension().location().toString(),box,-2000,phases,new BuildingScene.Flow(checks,List.of(link("root",lowCheck),link(lowCheck,big),link("root",highCheck),link(highCheck,ship))),true);
        var data=BuildingScene.Recording.empty(cfg).edit("base",point(overlap),"minecraft:stone","minecraft:dirt").edit("base",point(backing),"minecraft:stone","minecraft:diamond_block").edit(big,point(overlap),"minecraft:stone","minecraft:glass").edit(big,point(outer),"minecraft:stone","minecraft:glass").edit(ship,point(overlap),"minecraft:stone","minecraft:gold_block");
        for(String card:List.of("base",big,ship))data=data.markInitialized(card);
        var doc=JsonParser.parseString("{\"privateContent\":{\"studio\":{\"variables\":[{\"id\":\"multibuild:low\",\"name\":\"低\",\"domain\":\"player\",\"initial\":0},{\"id\":\"multibuild:high\",\"name\":\"高\",\"domain\":\"player\",\"initial\":0}],\"buildingScenes\":[]}}}").getAsJsonObject();
        var authored=new Gson().toJsonTree(cfg).getAsJsonObject();doc.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonArray("buildingScenes").add(authored);
        try{
            for(var pos:List.of(overlap,outer,backing))level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
            try(var store=new BuildingSceneStore(isolated)){var row=store.save(data,0);store.publish(id,row.revision());}
            BuildingSceneService.start(server,isolated);
            for(var p:List.of(a,b)){p.setPos(overlap.getX(),overlap.getY(),overlap.getZ());mod.getPlayerStateManager().getPlayerStateService().getOrCreate(p.getUUID());}
            ExternalVariableService.execute(a,doc,JsonParser.parseString("{\"operation\":\"publish\"}").getAsJsonObject());
            var low=VariableId.parse("multibuild:low");var high=VariableId.parse("multibuild:high");var bridge=mod.getHolderBridge();bridge.ofPlayer(a).set(low,1);bridge.ofPlayer(a).set(high,1);bridge.ofPlayer(b).set(low,1);bridge.ofPlayer(b).set(high,0);
            BuildingSceneService.refresh(a);BuildingSceneService.refresh(b);
            check(BuildingSceneService.visual(a,overlap,Blocks.STONE.defaultBlockState()).is(Blocks.GOLD_BLOCK),"high card covers low sibling");
            check(BuildingSceneService.visual(a,outer,Blocks.STONE.defaultBlockState()).is(Blocks.GLASS),"high card fallback must not hide outer sibling");
            check(BuildingSceneService.visual(a,backing,Blocks.STONE.defaultBlockState()).is(Blocks.DIAMOND_BLOCK),"one shared entry backdrop remains");
            check(BuildingSceneService.visual(b,overlap,Blocks.STONE.defaultBlockState()).is(Blocks.GLASS),"different observer retains own condition");
            var profile=new com.reality.core.creator.media.CanvasPeek(List.of(new com.reality.core.creator.media.CanvasPeek.Value(
                    com.reality.core.variable.VariableDomain.PLAYER,"multibuild:high",0)));
            var optical=BuildingSceneService.peekView(a,profile);
            check(optical.differs()&&optical.at(overlap,level.getBlockState(overlap)).is(Blocks.GLASS),"window chooses the low sibling under its own value");
            BuildingSceneService.sent(new net.neoforged.neoforge.event.level.ChunkWatchEvent.Sent(a,level.getChunkAt(overlap),level));
            var delta=optical.difference(SectionPos.of(overlap));int sample=(overlap.getY()&15)<<8|(overlap.getZ()&15)<<4|overlap.getX()&15;
            check(delta.length==4096&&delta[sample]==net.minecraft.world.level.block.Block.getId(Blocks.GLASS.defaultBlockState())+1,"optical section carries the correct replacement at YZX index");
            check(bridge.ofPlayer(a).effectiveRaw(high).orElseThrow()==1&&BuildingSceneService.visual(a,overlap,level.getBlockState(overlap)).is(Blocks.GOLD_BLOCK),"window leaves observer values and actual view untouched");
            var read=act(a,"read",id,null,null);var active=read.getAsJsonArray("entries").get(0).getAsJsonObject().getAsJsonArray("activePhases");check(active.size()==2&&active.get(0).getAsString().equals(ship),"status exposes all active cards in priority order");
            var layers=BuildingSceneService.cacheLayers(a,SectionPos.of(overlap));check(layers.size()==3,"cache receives two results and one backdrop");
            var composed=com.reality.common.creator.building.cache.BuildingLayerCompiler.compile(layers);
            var decoded=new ArrayList<com.reality.common.creator.building.cache.BuildingCacheBlob>();for(var content:composed.contents())decoded.add(com.reality.common.creator.building.cache.BuildingCacheBlob.decode(content.bytes()));
            var finalBlob=com.reality.common.creator.building.cache.BuildingSectionManifest.compose(decoded);
            for(var pos:List.of(overlap,outer,backing))if(SectionPos.of(pos).equals(SectionPos.of(overlap))){int index=((pos.getX()&15)<<8)|((pos.getZ()&15)<<4)|(pos.getY()&15);check(finalBlob.state(index).equals(net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(BuildingSceneService.visual(a,pos,Blocks.STONE.defaultBlockState()))),"client recipe matches observer projection");}
            check(com.reality.common.creator.building.cache.BuildingCacheBlob.hash(finalBlob.encode()).equals(composed.manifest().result()),"composed client cache hash matches advertised target");
            act(a,"record",id,big,doc);check(BuildingSceneService.visual(a,overlap,Blocks.STONE.defaultBlockState()).is(Blocks.GLASS),"editor locks exactly one card");
            BuildingSceneService.record(a,outer,Blocks.EMERALD_BLOCK.defaultBlockState());BuildingSceneService.flushPendingSaves();
            act(a,"resume",id,null,null);check(BuildingSceneService.visual(a,overlap,Blocks.STONE.defaultBlockState()).is(Blocks.GOLD_BLOCK),"resume restores high card");check(BuildingSceneService.visual(a,outer,Blocks.STONE.defaultBlockState()).is(Blocks.EMERALD_BLOCK),"edited lower sibling remains visible");
            bridge.ofPlayer(a).set(high,0);BuildingSceneService.refresh(a);check(BuildingSceneService.visual(a,overlap,Blocks.STONE.defaultBlockState()).is(Blocks.GLASS),"removing high reveals low");
            bridge.ofPlayer(a).set(high,1);BuildingSceneService.refresh(a);
            authored.getAsJsonArray("phases").get(0).getAsJsonObject().addProperty("priority",30);act(a,"reload",id,null,doc);
            check(BuildingSceneService.visual(a,overlap,Blocks.STONE.defaultBlockState()).is(Blocks.GLASS),"priority edit reverses overlap without losing sibling");
            bridge.ofPlayer(a).set(high,0);bridge.ofPlayer(a).set(low,0);BuildingSceneService.refresh(a);check(BuildingSceneService.visual(a,overlap,Blocks.STONE.defaultBlockState()).is(Blocks.DIRT),"all conditions off restores entry");
            act(a,"withdraw",id,null,doc);check(BuildingSceneService.visual(a,overlap,Blocks.STONE.defaultBlockState()).is(Blocks.STONE),"withdraw restores native world");
            for(var pos:List.of(overlap,outer,backing))check(level.getBlockState(pos).is(Blocks.STONE),"original world is never replaced");
            RealityMod.LOGGER.info("BUILDING_MULTI_CARD_PASS two observers, overlap, sibling ranges, cache layers, edit/resume, conditions, priority reload, original restoration");h.succeed();
        }finally{unregister.run();a.discard();b.discard();BuildingSceneService.start(server,root);}
    }
}

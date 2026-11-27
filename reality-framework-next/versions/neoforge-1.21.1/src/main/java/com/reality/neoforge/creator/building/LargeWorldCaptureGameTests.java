package com.reality.neoforge.creator.building;

import com.google.gson.*;
import com.reality.common.creator.building.BuildingScene;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.ExternalEditorGameTests;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.neoforged.neoforge.gametest.*;

import java.nio.file.*;
import java.util.*;

/** Opt-in native benchmark. Input is the unmodified gzip NBT payload of the Outer God blueprint.
 * The fixture setup and disk verification are outside the measured interval. Run only in a disposable GameTest world. */
@GameTestHolder("reality_large_capture_qa") @PrefixGameTestTemplate(false)
public final class LargeWorldCaptureGameTests {
    @GameTest(template="empty",timeoutTicks=200000)
    public static void imported_outer_god_reaches_durable_pack(GameTestHelper helper) throws Exception {
        var world=helper.getLevel();
        if(!(world.getServer() instanceof net.minecraft.gametest.framework.GameTestServer))throw new IllegalStateException("Dedicated GameTest world required");
        var input=Path.of(Objects.requireNonNull(System.getProperty("reality.shipStressData"),"Set shipStressData to the blueprint NBT payload"));
        var nbt=NbtIo.readCompressed(input,NbtAccounter.create(256L<<20));
        var regions=nbt.getList("BlockRegion",Tag.TAG_COMPOUND);
        var bySection=new HashMap<Long,CompoundTag>();
        for(var raw:regions){
            var r=(CompoundTag)raw;
            bySection.put(SectionPos.asLong(r.getInt("X"),r.getInt("Y"),r.getInt("Z")),r.getCompound("BlockStates"));
        }
        var biomes=world.registryAccess().registryOrThrow(Registries.BIOME);
        var blocks=world.registryAccess().lookupOrThrow(Registries.BLOCK);
        // Same fixed region layout on every run, one isolated server and no player edits.
        int cx0=64,cz0=64,nonEmpty=0;
        var columns=new ArrayList<ChunkPos>();
        var names=new TreeMap<String,String>();
        for(int x=0;x<42;x++)for(int z=0;z<37;z++){
            var cp=new ChunkPos(cx0+x,cz0+z);
            world.getChunkSource().addRegionTicket(TicketType.FORCED,cp,2,cp);
            var chunk=world.getChunk(cp.x,cp.z);
            columns.add(cp);
            for(int y=0;y<16;y++){
                var section=new LevelChunkSection(biomes);
                var src=bySection.get(SectionPos.asLong(x,y,z));
                if(src!=null){
                    var tags=src.getList("palette",Tag.TAG_COMPOUND);
                    var palette=new BlockState[tags.size()];
                    for(int i=0;i<palette.length;i++){
                        var tag=tags.getCompound(i);palette[i]=NbtUtils.readBlockState(blocks,tag);
                        String name=tag.getString("Name");
                        if(!name.equals(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(palette[i].getBlock()).toString()))throw new AssertionError("Unresolved fixture block "+name);
                        var properties=tag.getCompound("Properties");
                        if(!properties.isEmpty())name+="["+properties.getAllKeys().stream().sorted().map(k->k+"="+properties.getString(k)).collect(java.util.stream.Collectors.joining(","))+"]";
                        names.put(name,net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(palette[i]));
                    }
                    long[] data=src.getLongArray("data");
                    int bits=Math.max(4,32-Integer.numberOfLeadingZeros(palette.length-1)),per=64/bits;
                    for(int i=0;i<4096;i++){
                        int n=palette.length==1?0:(int)((data[i/per] >>> ((i%per)*bits))&((1L<<bits)-1));
                        var state=palette[n];
                        if(state.is(Blocks.STRUCTURE_VOID))continue;
                        if(!state.isAir())section.setBlockState(i&15,i>>>8,(i>>>4)&15,state,false);
                        nonEmpty++;
                    }
                }
                chunk.getSections()[chunk.getSectionIndexFromSectionY(y)]=section;
            }
        }
        if(nonEmpty!=2260039)throw new AssertionError("Blueprint occupied count "+nonEmpty);
        var server=world.getServer();
        var data=RealityMod.getInstance().getPathProvider().resolveWorldPaths(server).dataDir();
        var id=UUID.randomUUID().toString();var directory=data.resolve("large-capture-"+id);
        var actor=new ExternalEditorGameTests.Actor(world);actor.admin=true;actor.setGameMode(GameType.CREATIVE);
        var unregister=ExternalEditorGameTests.onlineForTest(server,actor);
        RealityMod.getInstance().getPlayerStateManager().getPlayerStateService().getOrCreate(actor.getUUID());
        var min=new BuildingScene.Pos(cx0*16,0,cz0*16);
        var box=new BuildingScene.Box(min,new BuildingScene.Pos(min.x()+657,242,min.z()+586));
        actor.setPos(min.x(),min.y()+2,min.z());
        var config=new BuildingScene.Config(id,"Outer God import",world.dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),false);
        var scenes=new JsonArray();scenes.add(new Gson().toJsonTree(config));
        var studio=new JsonObject();studio.add("buildingScenes",scenes);
        var content=new JsonObject();content.add("studio",studio);var doc=new JsonObject();doc.add("privateContent",content);
        var request=new JsonObject();request.addProperty("operation","capture");request.addProperty("sceneId",id);request.addProperty("cardId","base");request.addProperty("expectedRevision",0);
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("fixture-registry.json"),new Gson().toJson(names));
        BuildingSceneService.start(server,directory);
        long start=System.nanoTime();int tick=server.getTickCount();
        BuildingSceneService.execute(actor,request,doc);request.addProperty("operation","read");
        new Object(){
            long ready,durable,nextTick,previousSections;
            final boolean realtime="1".equals(System.getenv("RF_CAPTURE_REALTIME"));
            final Path manifest=directory.resolve("building-scenes").resolve(id+".json");
            void poll(){
                try{
                    if(realtime){
                        long left;
                        while((left=nextTick-System.nanoTime())>0)java.util.concurrent.locks.LockSupport.parkNanos(left);
                        nextTick=System.nanoTime()+50_000_000L;
                    }
                    if(ready==0){
                        var status=BuildingSceneService.execute(actor,request,null);
                        if(status.has("scan")){
                            var scan=status.getAsJsonObject("scan");
                            long completed=scan.get("completedSections").getAsLong();
                            if(scan.get("totalSections").getAsLong()!=24864 || completed<previousSections || completed>=24864
                                    || !status.get("message").getAsString().contains(completed+" / 24864 切片"))
                                throw new AssertionError("Incorrect in-progress board receipt: "+scan);
                            previousSections=completed;
                        }else{
                            if(previousSections==0 || !status.get("message").getAsString().contains("24864 / 24864 切片"))
                                throw new AssertionError("Missing final section receipt");
                            if(status.getAsJsonArray("entries").isEmpty())throw new AssertionError(status.toString());
                            ready=System.nanoTime();
                            if(!realtime){BuildingSceneService.flushPendingSaves();observeCommit();}
                        }
                    }
                    if(realtime && durable==0 && ready>0 && Files.isRegularFile(manifest))observeCommit();
                    if(durable>0 && (realtime || server.getTickCount()%20==0)){
                        var path=manifest;
                        var attrs=Files.getLastModifiedTime(path);
                        if(!attrs.equals(last)){
                            last=attrs;
                            var m=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                            var refs=m.getAsJsonObject("draft").getAsJsonObject("base");
                            if(!refs.asMap().values().stream().anyMatch(v->v.getAsJsonObject().has("generation"))){
                                RealityMod.LOGGER.info("LARGE_CAPTURE_PACK sections={} endMs={} pak={} extras={}",refs.size(),(System.nanoTime()-start)/1e6,m.get("pak"),m.get("extras"));
                                unregister.run();actor.discard();BuildingSceneService.start(server,data);
                                for(var cp:columns)world.getChunkSource().removeRegionTicket(TicketType.FORCED,cp,2,cp);
                                helper.succeed();return;
                            }
                        }
                    }
                    helper.runAfterDelay(1,this::poll);
                }catch(Exception error){throw new IllegalStateException(error);}
            }
            void observeCommit(){
                durable=System.nanoTime();
                RealityMod.LOGGER.info("LARGE_CAPTURE cells={} sourceSections={} ticks={} readyMs={} durableMs={} directory={}",box.volume(),regions.size(),server.getTickCount()-tick,(ready-start)/1e6,(durable-start)/1e6,directory);
            }
            java.nio.file.attribute.FileTime last;
        }.poll();
    }
}

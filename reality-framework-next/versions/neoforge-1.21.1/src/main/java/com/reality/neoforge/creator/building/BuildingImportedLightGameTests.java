package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.*;
import com.reality.common.creator.building.cache.*;
import com.reality.common.creator.building.storage.BuildingPreparedPak;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.lighting.*;
import net.neoforged.neoforge.gametest.*;
import java.nio.file.*;
import java.util.*;

@GameTestHolder("reality_building_qa") @PrefixGameTestTemplate(false)
public final class BuildingImportedLightGameTests {
    @GameTest(template="empty",batch="importedLights",timeoutTicks=800)
    public static void draft_pack_light_matches_native_and_survives_reopen(GameTestHelper h)throws Exception{
        var level=h.getLevel();var origin=h.absolutePos(BlockPos.ZERO);
        var at=SectionPos.of(origin.getX()>>4,14,origin.getZ()>>4);
        var min=new BuildingScene.Pos(at.minBlockX(),at.minBlockY(),at.minBlockZ());
        var box=new BuildingScene.Box(min,new BuildingScene.Pos(min.x()+15,min.y()+15,min.z()+15));
        String id=UUID.randomUUID().toString();
        var config=new BuildingScene.Config(id,"Lit draft",level.dimension().location().toString(),box,0,List.of(),new BuildingScene.Flow(List.of(),List.of()),false);
        // Stone across the entire shell gives both a dark sky certificate and a non-uniform block layer inside.
        var buffer=new BuildingCaptureBuffer(box);
        buffer.acceptSection((x,y,z)->{
            var state=(x==0||x==15||y==0||y==15||z==0||z==15||x==7&&y<8)?Blocks.STONE.defaultBlockState():
                    x==3&&y==5&&z==10?Blocks.GLOWSTONE.defaultBlockState():Blocks.AIR.defaultBlockState();
            level.setBlock(new BlockPos(min.x()+x,min.y()+y,min.z()+z),state,18);
            return new BuildingScene.Cell(BlockStateParser.serialize(state));
        },null);
        var data=buffer.finish(BuildingScene.Recording.empty(config),"base").markInitialized("base");
        var directory=Files.createTempDirectory("rf-import-presets");
        var producer=new BuildingImportPresets();var disk=new BuildingHybridStorage(directory,BuildingMcaDeltas::new,producer);
        var entry=new BuildingSceneStore.Entry(1,data,null,false);
        disk.write(entry);if(!disk.preparePending()||disk.preparePending())throw new AssertionError("Expected exactly one PAK commit");
        // Reconstruct the frame solely from the committed PAK, with a fresh registry and no warm client cache.
        var loaded=new BuildingImportPresets();
        var fresh=new BuildingHybridStorage(directory,BuildingMcaDeltas::new,loaded);
        var reopened=fresh.read(directory.resolve(id+".json"));
        var projection=reopened.draft().cardProjectionSlices("base",List.of()).values().iterator().next();
        var hash=projection.prepared().manifest().result();
        byte[] frame=loaded.frame(hash);
        if(reopened.enabled()||reopened.published()!=null||frame==null||frame.length!=2048||
                loaded.sky.flags(reopened.draft(),"base",at.asLong())==0)throw new AssertionError("Missing persisted lights or draft applied");
        // Register exactly the geometry in this private engine. A live chunk also contains unrelated
        // terrain emitters far below the fixture that would require their own engine sections.
        var chunks=new HashMap<Long,ProtoChunk>();
        var biomes=level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME);
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            var cp=new ChunkPos(at.x()+x,at.z()+z);
            var sections=new LevelChunkSection[level.getSectionsCount()];
            if(x==0&&z==0){
                int i=level.getSectionIndexFromSectionY(at.y());
                sections[i]=level.getChunk(cp.x,cp.z).getSection(i);
            }
            chunks.put(cp.toLong(),new ProtoChunk(cp,net.minecraft.world.level.chunk.UpgradeData.EMPTY,sections,
                    new net.minecraft.world.ticks.ProtoChunkTicks<>(),new net.minecraft.world.ticks.ProtoChunkTicks<>(),level,biomes,null));
        }
        var light=new LevelLightEngine(new LightChunkGetter(){
            public LightChunk getChunkForLighting(int x,int z){return chunks.get(ChunkPos.asLong(x,z));}
            public BlockGetter getLevel(){return level;}
        },true,false);
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
            var cp=new ChunkPos(at.x()+x,at.z()+z);
            for(int y=at.y()-1;y<=at.y()+1;y++)light.updateSectionStatus(SectionPos.of(cp,y),false);
        }
        light.runLightUpdates();
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)light.propagateLightSources(new ChunkPos(at.x()+x,at.z()+z));
        do{light.runLightUpdates();}while(light.hasLightWork());
        var cooked=new DataLayer(frame);var vanilla=light.getLayerListener(LightLayer.BLOCK);
        for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)
            if(vanilla.getLightValue(new BlockPos(min.x()+x,min.y()+y,min.z()+z))!=cooked.get(x,y,z))
                throw new AssertionError("Wrong persisted light at "+x+","+y+","+z);
        // Swap only the draft in an already published board. Never attach its sky index to a different source.
        var airBuffer=new BuildingCaptureBuffer(box);
        airBuffer.acceptUniform(new BuildingScene.Cell("minecraft:air"),null);
        var air=airBuffer.finish(BuildingScene.Recording.empty(config),"base").markInitialized("base");
        fresh.write(new BuildingSceneStore.Entry(2,air,reopened.draft(),true));
        if(!fresh.preparePending())throw new AssertionError("Edited draft was not prepared");
        var third=new BuildingImportPresets();
        var thirdRead=new BuildingHybridStorage(directory,BuildingMcaDeltas::new,third).read(directory.resolve(id+".json"));
        if(third.sky.flags(thirdRead.published(),"base",at.asLong())==0||third.sky.flags(thirdRead.draft(),"base",at.asLong())!=0)
            throw new AssertionError("Draft and published lights crossed");
        h.succeed();
    }
}

package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingSliceHeights;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.Random;

@GameTestHolder("reality_section_replace_qa")
@PrefixGameTestTemplate(false)
public final class ClientHeightmapUpdatesGameTests {
    private static final Heightmap.Types[] TYPES = { Heightmap.Types.MOTION_BLOCKING,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE };
    private static final BlockState[] PALETTE = { Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState(),
            Blocks.WATER.defaultBlockState(), Blocks.OAK_LEAVES.defaultBlockState(), Blocks.GLASS.defaultBlockState(),
            Blocks.SHORT_GRASS.defaultBlockState(), Blocks.OAK_SLAB.defaultBlockState(), Blocks.CHEST.defaultBlockState() };
    private static void check(boolean value, String message) { if (!value) throw new GameTestAssertException(message); }

    private static BlockState[] snapshot(LevelChunk chunk, int y) {
        var section = chunk.getSection(chunk.getSectionIndex(y));
        var states = new BlockState[4096];
        for (int i=0;i<4096;i++) states[i]=section.getBlockState(i>>8,i&15,i>>4&15);
        return states;
    }
    private static void install(LevelChunk chunk, int y, BlockState[] states) {
        var section = chunk.getSection(chunk.getSectionIndex(y));
        for (int i=0;i<4096;i++) section.setBlockState(i>>8,i&15,i>>4&15,states[i]);
    }
    private static void compare(LevelChunk actual, LevelChunk oracle, String phase) {
        ClientHeightmapUpdates.rebuild(oracle);
        for (var type:TYPES) for (int x=0;x<16;x++) for (int z=0;z<16;z++)
            check(actual.getHeight(type,x,z)==oracle.getHeight(type,x,z),phase+" "+type+" "+x+","+z);
    }
    private static void replace(LevelChunk actual, LevelChunk oracle, int y, BlockState[] states, boolean incremental) {
        var changed=ClientSectionDifference.between(actual.getSection(actual.getSectionIndex(y)).getStates(),i->states[i]);
        install(actual,y,states);install(oracle,y,states);
        var names=new String[4096];for(int i=0;i<4096;i++)names[i]=BlockStateParser.serialize(states[i]);
        var blob=new BuildingCacheBlob(names,new java.util.BitSet());var palette=new BlockState[blob.palette().size()+1];
        for(int i=0;i<4096;i++)palette[blob.paletteIndex(i)]=states[i];
        var index=BuildingSliceHeights.create(blob,ClientHeightmapUpdates.predicateFlags(palette));
        check(ClientHeightmapUpdates.afterReplacement(actual,y,i->states[i],changed,index)==incremental,"expected calibration/incremental path");
        compare(actual,oracle,"section "+y);
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void first_install_uses_verified_heights_only_for_an_otherwise_empty_column(GameTestHelper helper) {
        ClientHeightmapUpdates.clear();
        var actual=new LevelChunk(helper.getLevel(),new ChunkPos(109,101));
        var oracle=new LevelChunk(helper.getLevel(),new ChunkPos(110,101));
        var states=new BlockState[4096];
        Arrays.fill(states,PALETTE[0]);
        for(int i=0;i<4096;i+=29) states[i]=PALETTE[1+(i%5)];
        for(var type:TYPES) {
            var map=(com.reality.neoforge.mixin.BuildingHeightmapAccess)actual.getOrCreateHeightmapUnprimed(type);
            for(int x=0;x<16;x++)for(int z=0;z<16;z++) map.reality$setHeight(x,z,210);
        }
        replace(actual,oracle,-32,states,false);
        check(ClientHeightmapUpdates.indexedCalibrations()==1,"all four native maps used the sole current slice");
        ClientHeightmapUpdates.invalidate(109,101);
        var roof=new BlockState[4096];Arrays.fill(roof,PALETTE[0]);roof[15<<8|11<<4|5]=PALETTE[1];
        install(actual,96,roof);install(oracle,96,roof);
        replace(actual,oracle,-32,states,false);
        check(ClientHeightmapUpdates.indexedCalibrations()==1,"neighbor section kept native calibration");
        ClientHeightmapUpdates.clear();
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void native_edits_invalidate_lower_section_index_before_top_removal(GameTestHelper helper) {
        var actual=new LevelChunk(helper.getLevel(),new ChunkPos(106,100));
        var oracle=new LevelChunk(helper.getLevel(),new ChunkPos(107,100));
        var states=new BlockState[4096];Arrays.fill(states,PALETTE[0]);
        replace(actual,oracle,0,states,false);
        Arrays.fill(states,PALETTE[1]);replace(actual,oracle,64,states,true);
        var position=new BlockPos(actual.getPos().getMinBlockX()+3,5,actual.getPos().getMinBlockZ()+7);
        ClientHeightmapUpdates.nativeChanged(position);
        actual.getSection(actual.getSectionIndex(5)).setBlockState(3,5,7,PALETTE[1]);
        oracle.getSection(oracle.getSectionIndex(5)).setBlockState(3,5,7,PALETTE[1]);
        for(var type:TYPES)actual.getOrCreateHeightmapUnprimed(type).update(3,5,7,PALETTE[1]);
        Arrays.fill(states,PALETTE[0]);replace(actual,oracle,64,states,true);
        for(var type:TYPES)check(actual.getHeight(type,3,7)==5,"stale empty summary must not hide the native block");
        ClientHeightmapUpdates.invalidate(106,100);ClientHeightmapUpdates.invalidate(107,100);
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=80)
    public static void incremental_heightmaps_match_native_full_rebuild_across_sections(GameTestHelper helper) {
        // Separate identities/positions: rebuilding the oracle must not re-prime the candidate.
        var actual=new LevelChunk(helper.getLevel(),new ChunkPos(100,100));
        var oracle=new LevelChunk(helper.getLevel(),new ChunkPos(101,100));
        var states=new BlockState[4096];Arrays.fill(states,PALETTE[1]);
        replace(actual,oracle,-32,states,false);
        Arrays.fill(states,PALETTE[2]);replace(actual,oracle,64,states,true);
        Arrays.fill(states,PALETTE[3]);replace(actual,oracle,80,states,true);
        // Many changes below the top, including water/leaves' different height predicates.
        Arrays.fill(states,PALETTE[4]);replace(actual,oracle,64,states,true);
        Arrays.fill(states,PALETTE[0]);replace(actual,oracle,80,states,true);
        replace(actual,oracle,64,states,true);
        replace(actual,oracle,-32,states,true);
        var random=new Random(0x48E19L);
        for(int round=0;round<48;round++) {
            int y=new int[]{-64,-32,0,64,80,192,304}[round%7];
            states=snapshot(actual,y);
            for(int n=0;n<256+round*23;n++)states[random.nextInt(4096)]=PALETTE[random.nextInt(PALETTE.length)];
            replace(actual,oracle,y,states,true);
        }
        for(int y:new int[]{304,192,80,64,0,-32,-64}) {
            Arrays.fill(states,PALETTE[0]);replace(actual,oracle,y,states,true);
        }
        for(var type:TYPES)check(actual.getHeight(type,8,8)==actual.getMinBuildHeight()-1,"empty negative-y column clears");
        ClientHeightmapUpdates.invalidate(100,100);ClientHeightmapUpdates.invalidate(101,100);
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void heightmap_proof_expires_on_reload_new_chunk_and_connection_clear(GameTestHelper helper) {
        var actual=new LevelChunk(helper.getLevel(),new ChunkPos(102,100));
        var oracle=new LevelChunk(helper.getLevel(),new ChunkPos(103,100));
        var states=new BlockState[4096];Arrays.fill(states,PALETTE[1]);
        replace(actual,oracle,64,states,false);
        // Simulate a native whole-column packet: no individual block callbacks and
        // some maps still contain prior heights. Client packet/unload hooks call
        // this same helper; this server GameTest does not instantiate Minecraft.
        ClientHeightmapUpdates.invalidate(102,100);
        Arrays.fill(states,PALETTE[0]);install(actual,64,states);install(oracle,64,states);
        replace(actual,oracle,64,states,false);
        replace(actual,oracle,64,states,true);
        actual=new LevelChunk(helper.getLevel(),new ChunkPos(102,100));
        replace(actual,oracle,64,states,false);
        ClientHeightmapUpdates.clear();
        replace(actual,oracle,64,states,false);
        ClientHeightmapUpdates.invalidate(102,100);ClientHeightmapUpdates.invalidate(103,100);
        helper.succeed();
    }
}

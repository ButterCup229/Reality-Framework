package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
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
import java.util.BitSet;

@GameTestHolder("reality_section_replace_qa")
@PrefixGameTestTemplate(false)
public final class ClientSectionReplacementGameTests {
    private static void check(boolean value,String message){
        if(!value)throw new GameTestAssertException(message);
    }

    private static BuildingCacheBlob blob(BlockState[] states){
        var names=new String[4096];
        for(int index=0;index<4096;index++)if(states[index]!=null)names[index]=BlockStateParser.serialize(states[index]);
        return new BuildingCacheBlob(names,new BitSet());
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void packed_palette_matches_every_coordinate_across_bit_widths(GameTestHelper helper){
        var original=new LevelChunk(helper.getLevel(),new ChunkPos(0,0)).getSection(
                helper.getLevel().getSectionIndex(64));
        var registry=new java.util.ArrayList<BlockState>();
        for(var state:net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY){
            if(!state.hasBlockEntity())registry.add(state);
            if(registry.size()==256)break;
        }
        for(int count:new int[]{1,2,16,17,33,65,129,256}){
            var states=new BlockState[4096];var names=new String[4096];var resolved=new BlockState[count+1];
            for(int i=0;i<4096;i++){
                int id=i<count?i:Math.floorMod((i>>8)*31+(i&15)*7+(i>>4&15)*11,count);
                states[i]=registry.get(id);names[i]="test:state_"+id;resolved[id+1]=states[i];
            }
            var blob=new BuildingCacheBlob(names,new BitSet());
            var prepared=ClientSectionReplacement.Prepared.fromPalette(blob,resolved);
            check(prepared!=null,"complete palette must prepare");
            prepared.applyTo(original);
            for(int i=0;i<4096;i++)check(original.getBlockState(i>>8,i&15,i>>4&15)==states[i],"packed coordinate at width "+count);
            if(count==2){
                resolved[2]=resolved[1];
                var aliased=ClientSectionReplacement.Prepared.fromPalette(blob,resolved);
                aliased.applyTo(original);
                check(!original.getStates().maybeHas(s->s!=resolved[1]),"aliased registry states collapse to one entry");
                resolved[2]=Blocks.CHEST.defaultBlockState();
                check(ClientSectionReplacement.Prepared.fromPalette(blob,resolved)==null,"container requires native handling");
                names[0]=null;
                check(ClientSectionReplacement.Prepared.fromPalette(new BuildingCacheBlob(names,new BitSet()),resolved)==null,"sparse blob requires native handling");
            }
        }
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void prepared_native_palette_preserves_axes_counts_biomes_and_ownership(GameTestHelper helper){
        var chunk=new LevelChunk(helper.getLevel(),new ChunkPos(0,0));
        var original=chunk.getSection(chunk.getSectionIndex(64));
        var palette=new BlockState[]{Blocks.STONE.defaultBlockState(),Blocks.GLASS.defaultBlockState(),
                Blocks.AIR.defaultBlockState(),Blocks.WATER.defaultBlockState(),
                Blocks.OAK_LEAVES.defaultBlockState(),Blocks.GLOWSTONE.defaultBlockState()};
        var states=new BlockState[4096];
        for(int index=0;index<4096;index++)states[index]=palette[((index>>8)+2*(index&15)+3*(index>>4&15))%palette.length];
        var prepared=ClientSectionReplacement.Prepared.create(blob(states),states);
        check(prepared!=null,"complete structural palette is eligible");
        check(!prepared.clearsToAir(),"mixed non-air palettes cannot use the sparse-clear route");
        var first=prepared.copyWithBiomes(original);
        var second=prepared.copyWithBiomes(original);
        for(int index=0;index<4096;index++)check(first.getBlockState(index>>8,index&15,index>>4&15)==states[index],"native x/y/z coordinates match section packet order");
        check(first.getBiomes()==original.getBiomes(),"biome data is preserved");
        check(!first.hasOnlyAir()&&first.isRandomlyTickingBlocks(),"native block counters are recalculated");
        first.setBlockState(1,2,3,Blocks.CHEST.defaultBlockState());
        check(second.getBlockState(1,2,3)==states[(1<<8)|(3<<4)|2],"applications own independent palette copies");
        check(original.hasOnlyAir(),"preparing a replacement does not mutate the old section");
        var originalPalette=original.getStates();
        var originalSnapshot=ClientSectionReplacement.snapshot(originalPalette);
        prepared.applyTo(original);
        check(original.getStates()==originalPalette,"native palette update preserves container identity");
        for(int index=0;index<4096;index++)check(original.getBlockState(index>>8,index&15,index>>4&15)==states[index],"in-place native palette decoding preserves coordinates");
        ClientSectionReplacement.Prepared.restore(original,originalSnapshot);
        check(original.hasOnlyAir()&&original.getStates()==originalPalette,"rollback restores state and native counters in place");
        states[0]=Blocks.CHEST.defaultBlockState();
        check(ClientSectionReplacement.Prepared.create(blob(states),states)==null,"block entity targets use cell application");
        states[0]=Blocks.STONE.defaultBlockState();states[4095]=null;
        check(ClientSectionReplacement.Prepared.create(blob(states),states)==null,"partial coverage cannot replace a complete section");
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void uniform_snapshot_survives_native_read_and_rollback(GameTestHelper helper){
        var chunk=new LevelChunk(helper.getLevel(),new ChunkPos(0,0));
        var section=chunk.getSection(chunk.getSectionIndex(64));
        var states=new BlockState[4096];
        for(var block:new net.minecraft.world.level.block.Block[]{Blocks.STONE,Blocks.GLASS,Blocks.GLOWSTONE,Blocks.AIR}){
            var before=section.getBlockState(0,0,0);
            var snapshot=ClientSectionReplacement.snapshot(section.getStates());
            Arrays.fill(states,block.defaultBlockState());
            var prepared=ClientSectionReplacement.Prepared.create(blob(states),states);
            prepared.applyTo(section);
            for(int i=0;i<4096;i++)check(snapshot.get(i>>8,i&15,i>>4&15)==before,"uniform snapshot changed during native read");
            check(section.getBlockState(0,0,0)==block.defaultBlockState(),"new state committed");
            ClientSectionReplacement.Prepared.restore(section,snapshot);
            check(section.getBlockState(0,0,0)==before,"uniform rollback restores actual old state");
            prepared.applyTo(section);
        }
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void six_independent_section_images_remain_editable_after_publication(GameTestHelper helper) throws Exception {
        var chunk = new LevelChunk(helper.getLevel(), new ChunkPos(0, 0));
        var kinds = new BlockState[]{null, Blocks.AIR.defaultBlockState(), Blocks.WATER.defaultBlockState(),
                Blocks.OAK_LEAVES.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.LAVA.defaultBlockState()};
        var sections = new net.minecraft.world.level.chunk.LevelChunkSection[6];
        var original = new Object[sections.length];
        var names = new String[kinds.length];
        for (int k = 1; k < kinds.length; k++) names[k] = BlockStateParser.serialize(kinds[k]);
        var label = new String[4096];
        var start = new java.util.concurrent.CyclicBarrier(sections.length);
        var jobs = new java.util.ArrayList<java.util.concurrent.Future<ClientSectionReplacement.Prepared>>();
        var workers = java.util.concurrent.Executors.newFixedThreadPool(sections.length);
        try {
            for (int i = 0; i < sections.length; i++) {
                final int slice = i;
                sections[i] = chunk.getSection(i);
                original[i] = sections[i].getStates();
                for (int n = 0; n < label.length; n++) label[n] = names[1 + (n + slice) % 5];
                var input = new BuildingCacheBlob(label, new BitSet());
                var resolved = new BlockState[kinds.length];
                for (int k = 0; k < 5; k++) resolved[k + 1] = kinds[1 + (k + slice) % 5];
                jobs.add(workers.submit(() -> {
                    start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    return ClientSectionReplacement.Prepared.fromPalette(input, resolved);
                }));
            }
            for (int i = 0; i < sections.length; i++) {
                var image = jobs.get(i).get(15, java.util.concurrent.TimeUnit.SECONDS);
                var section = sections[i];
                var reference = image.copyWithBiomes(section);
                check(section.hasOnlyAir(), "workers must not touch the loaded world");
                image.applyTo(section);
                check(original[i] == section.getStates(), "a published image retains its native palette container");
                check(section.hasOnlyAir() == reference.hasOnlyAir()
                        && section.isRandomlyTickingBlocks() == reference.isRandomlyTickingBlocks()
                        && section.isRandomlyTickingFluids() == reference.isRandomlyTickingFluids(), "vanilla ticking counts");
                var a = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
                var b = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
                try {
                    section.write(a); reference.write(b);
                    check(a.equals(b), "published contents, native block count and biomes match a full native recount");
                } finally { a.release(); b.release(); }
                for (int n = 0; n < 4096; n++)
                    check(section.getBlockState(n >> 8, n & 15, n >> 4 & 15) == kinds[1 + (n + i) % 5], "independent cell");
                section.setBlockState(0, 0, 0, Blocks.GLASS.defaultBlockState());
                check(reference.getBlockState(0, 0, 0) == kinds[1 + i % 5], "subsequent world writes are private");
            }
        } finally {
            workers.shutdownNow();
        }
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void worker_light_masks_match_native_for_stairs_logs_and_dynamic_shapes(GameTestHelper helper){
        var air = Blocks.AIR.defaultBlockState();
        var chunk = new LevelChunk(helper.getLevel(), new ChunkPos(0,0));
        var source = ClientSectionReplacement.snapshot(chunk.getSection(chunk.getSectionIndex(64)).getStates());
        var dynamic = net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.iterator();
        BlockState contextual = null;
        while (dynamic.hasNext() && contextual == null) {
            var state = dynamic.next();
            if (state.getBlock().hasDynamicShape()) contextual = state;
        }
        check(contextual != null, "fixture requires a native dynamic-shape block");
        var targets = new BlockState[]{Blocks.OAK_STAIRS.defaultBlockState(), Blocks.OAK_LOG.defaultBlockState(),
                Blocks.GLASS.defaultBlockState(), Blocks.GLOWSTONE.defaultBlockState(), contextual};
        var prepared = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> ClientSectionDifference.prepare(source, i -> targets[i % targets.length])).join();
        for (int i = 0; i < 4096; i++) {
            int entry = i % targets.length;
            check(prepared.changed().get(i), "changed cell was lost");
            check(prepared.needsWorld().get(i) == (entry == targets.length - 1), "wrong ownership for " + targets[entry]);
            if (entry == targets.length - 1) continue;
            var pos = new net.minecraft.core.BlockPos(i >> 8, 64 + (i & 15), i >> 4 & 15);
            boolean expected = net.minecraft.world.level.lighting.LightEngine.hasDifferentLightProperties(chunk,pos,air,targets[entry]);
            check(prepared.checkLight().get(i) == expected, "native light difference at " + pos);
        }
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void native_heightmaps_follow_solid_then_empty_replacement(GameTestHelper helper){
        var chunk=new LevelChunk(helper.getLevel(),new ChunkPos(0,0));
        int section=chunk.getSectionIndex(64);
        var states=new BlockState[4096];Arrays.fill(states,Blocks.STONE.defaultBlockState());
        var solid=ClientSectionReplacement.Prepared.create(blob(states),states);
        chunk.getSections()[section]=solid.copyWithBiomes(chunk.getSection(section));
        ClientSectionReplacement.Prepared.rebuildHeightmaps(chunk);
        for(var type:new Heightmap.Types[]{Heightmap.Types.MOTION_BLOCKING,Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                Heightmap.Types.OCEAN_FLOOR,Heightmap.Types.WORLD_SURFACE})check(chunk.getHeight(type,3,7)==79,"solid replacement raises native heightmap");
        Arrays.fill(states,Blocks.AIR.defaultBlockState());
        var air=ClientSectionReplacement.Prepared.create(blob(states),states);
        check(air.clearsToAir(),"uniform native air enables sparse-clear replacement");
        chunk.getSections()[section]=air.copyWithBiomes(chunk.getSection(section));
        var all=new BitSet(4096);all.set(0,4096);
        check(ClientHeightmapUpdates.afterReplacement(chunk,64,i->states[i],all),"already calibrated all-air column takes the empty shortcut");
        for(var type:new Heightmap.Types[]{Heightmap.Types.MOTION_BLOCKING,Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                Heightmap.Types.OCEAN_FLOOR,Heightmap.Types.WORLD_SURFACE})for(int x=0;x<16;x++)for(int z=0;z<16;z++)
                    check(chunk.getHeight(type,x,z)==chunk.getMinBuildHeight()-1,"empty replacement clears every old heightmap column");
        helper.succeed();
    }
}

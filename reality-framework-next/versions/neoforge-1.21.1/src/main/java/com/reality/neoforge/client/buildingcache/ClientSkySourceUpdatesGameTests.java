package com.reality.neoforge.client.buildingcache;

import com.reality.neoforge.RealityMod;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Random;

/** Independent oracle is the current native full-column implementation. These
 * fixtures use detached chunks; they never edit the saved test/world terrain. */
@GameTestHolder("reality_sky_sources_qa")
@PrefixGameTestTemplate(false)
public final class ClientSkySourceUpdatesGameTests {
    private static int comparedColumns;
    private static final BlockState[] PALETTE = {
            Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.GLASS.defaultBlockState(),
            Blocks.WATER.defaultBlockState(), Blocks.OAK_LEAVES.defaultBlockState(), Blocks.OAK_SLAB.defaultBlockState(),
            Blocks.OAK_STAIRS.defaultBlockState(), Blocks.SNOW.defaultBlockState(), Blocks.GLOWSTONE.defaultBlockState()
    };

    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }
    private static BlockState[] filled(BlockState state) {
        var result = new BlockState[4096]; Arrays.fill(result, state); return result;
    }
    private static void install(LevelChunk chunk, int y, BlockState[] states) {
        var section = chunk.getSection(chunk.getSectionIndex(y));
        for (int i=0;i<4096;i++) section.setBlockState(i>>8,i&15,i>>4&15,states[i]);
    }
    private static void compare(LevelChunk chunk, String phase) {
        // A separate native map runs on precisely the same final block inputs.
        var oracle = new net.minecraft.world.level.lighting.ChunkSkyLightSources(chunk);
        oracle.fillFrom(chunk);
        for (int x=0;x<16;x++) for (int z=0;z<16;z++)
            check(chunk.getSkyLightSources().getLowestSourceY(x,z)==oracle.getLowestSourceY(x,z),
                    phase+" sky-source differs at "+x+","+z);
        check(chunk.getSkyLightSources().getHighestLowestSourceY()==oracle.getHighestLowestSourceY(),phase+" maximum differs");
        comparedColumns+=256;
    }

    @GameTest(template="empty",timeoutTicks=80)
    public static void runtime_sparse_fill_matches_native_below_roof_and_at_section_faces(GameTestHelper helper) {
        for (boolean topFaces : new boolean[]{false, true}) {
            var chunk = new LevelChunk(helper.getLevel(),new ChunkPos(136,131));
            var base = filled(Blocks.AIR.defaultBlockState());
            for (int x=0;x<8;x++) for (int z=0;z<16;z++)
                base[x<<8|z<<4] = (topFaces ? Blocks.OAK_SLAB : Blocks.STONE).defaultBlockState();
            install(chunk,80,base);
            ClientSkySourceUpdates.clear();
            ClientSkySourceUpdates.rebuild(chunk);
            var target = filled(Blocks.AIR.defaultBlockState());
            var names = new String[4096];
            for (int i=0;i<4096;i++) {
                if ((i % 11) == 0) target[i] = PALETTE[1 + (i % (PALETTE.length-1))];
                names[i] = net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(target[i]);
            }
            var blob = new com.reality.common.creator.building.cache.BuildingCacheBlob(names,new BitSet());
            var resolved = new BlockState[blob.palette().size()+1];
            for (int i=0;i<4096;i++) resolved[blob.paletteIndex(i)]=target[i];
            var original = ClientSectionReplacement.snapshot(chunk.getSection(chunk.getSectionIndex(64)).getStates());
            var diff = ClientSectionDifference.fromAir(blob,resolved);
            check(diff.needsWorld().isEmpty(),"static test palette");
            var plan = java.util.concurrent.CompletableFuture.supplyAsync(() -> SparseSectionFill.compute(blob,resolved,diff)).join();
            install(chunk,64,target);
            ClientSkySourceUpdates.afterReplacement(chunk,64,diff.changed(),original,plan);
            compare(chunk,"runtime sparse fill topFaces="+topFaces);
        }
        ClientSkySourceUpdates.clear();
        helper.succeed();
    }
    @GameTest(template="empty",timeoutTicks=80)
    public static void cached_column_heights_require_an_exact_static_skylight_predicate(GameTestHelper helper) {
        var chunk = new LevelChunk(helper.getLevel(), new ChunkPos(137,132));
        var target = filled(Blocks.AIR.defaultBlockState());
        var names = new String[target.length];
        for (int i=0; i<target.length; i++) {
            if (i%13==0) target[i]=(i%2==0 ? Blocks.STONE : Blocks.GLOWSTONE).defaultBlockState();
            names[i]=net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(target[i]);
        }
        var blob=new com.reality.common.creator.building.cache.BuildingCacheBlob(names,new BitSet());
        var warm=new ClientBuildingCache.Warm(blob,target);
        var plan=warm.skyFromHeights();
        check(plan!=null && plan==warm.skyFromHeights(),"static palette reuses its index");
        var scanned=SparseSectionFill.compute(blob,warm.palette,warm.airSource);
        for (int x=0;x<16;x++) for (int z=0;z<16;z++)
            check(plan.top(x,z)==Math.max(0,scanned.top(x,z)),"index agrees with independent cell scan");
        var old=ClientSectionReplacement.snapshot(chunk.getSection(chunk.getSectionIndex(64)).getStates());
        ClientSkySourceUpdates.clear();
        ClientSkySourceUpdates.rebuild(chunk);
        install(chunk,64,target);
        ClientSkySourceUpdates.afterReplacement(chunk,64,warm.airSource.changed(),old,plan);
        compare(chunk,"cached index from air");
        check(SparseSectionFill.fromHeights(warm.heightIndex,
                new BlockState[]{null,Blocks.OAK_SLAB.defaultBlockState()})==null,"directional faces keep native scan");
        check(SparseSectionFill.fromHeights(warm.heightIndex,
                new BlockState[]{null,Blocks.MOVING_PISTON.defaultBlockState()})==null,"dynamic state keeps native scan");
        ClientSkySourceUpdates.clear();
        helper.succeed();
    }

    private static void replace(LevelChunk chunk, int y, BlockState[] states) {
        var before=ClientSectionReplacement.snapshot(chunk.getSection(chunk.getSectionIndex(y)).getStates());
        var changes=ClientSectionDifference.between(before,i->states[i]);
        install(chunk,y,states);
        ClientSkySourceUpdates.afterReplacement(chunk,y,changes,before);
        compare(chunk,"section "+y);
    }

    @GameTest(template="empty",timeoutTicks=120)
    public static void sources_match_native_after_dense_sparse_roof_and_vertical_boundary_edits(GameTestHelper helper) {
        comparedColumns=0;
        ClientSkySourceUpdates.clear();
        var chunk=new LevelChunk(helper.getLevel(),new ChunkPos(134,131));
        var air=filled(PALETTE[0]);
        replace(chunk,64,filled(PALETTE[1]));
        replace(chunk,80,filled(PALETTE[1]));
        long scanned=ClientSkySourceUpdates.diagnostics().scannedColumns();
        replace(chunk,64,air);
        check(ClientSkySourceUpdates.diagnostics().scannedColumns()==scanned,"unchanged roof avoids lower scan");
        replace(chunk,80,air);
        replace(chunk,64,filled(PALETTE[5]));
        replace(chunk,80,filled(PALETTE[2]));
        replace(chunk,64,air);
        // Same x/z, Y=15/16 boundary, then full removal down through negative Y.
        var edge=filled(PALETTE[0]);edge[(7<<8)|(11<<4)|15]=PALETTE[1];
        replace(chunk,-64,edge);
        edge=filled(PALETTE[0]);edge[(7<<8)|(11<<4)]=PALETTE[5];
        replace(chunk,-48,edge);replace(chunk,-48,air);replace(chunk,-64,air);
        var random=new Random(0x51C0A11L);
        int[] levels={-64,-48,-16,0,64,80,192,304};
        for(int round=0;round<96;round++) {
            int y=levels[round%levels.length];
            var current=chunk.getSection(chunk.getSectionIndex(y));
            var states=new BlockState[4096];
            for(int i=0;i<4096;i++)states[i]=current.getBlockState(i>>8,i&15,i>>4&15);
            for(int n=0;n<1+(round*97)%4096;n++) states[random.nextInt(4096)]=PALETTE[random.nextInt(PALETTE.length)];
            replace(chunk,y,states);
        }
        for(int y:levels)replace(chunk,y,air);
        check(chunk.getSkyLightSources().getLowestSourceY(7,11)==Integer.MIN_VALUE,"empty sources extend below world");
        RealityMod.LOGGER.info("SKY_SOURCE_EXACT_PASS comparisons={} {}",comparedColumns,ClientSkySourceUpdates.diagnostics());
        ClientSkySourceUpdates.clear();helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void invalidation_chunk_identity_and_dynamic_shapes_keep_native_rebuild(GameTestHelper helper) {
        ClientSkySourceUpdates.clear();
        var chunk=new LevelChunk(helper.getLevel(),new ChunkPos(136,131));
        var air=filled(PALETTE[0]);
        replace(chunk,64,filled(PALETTE[1]));
        long count=ClientSkySourceUpdates.diagnostics().fullRebuilds();
        // A packet/mutation bypasses the palette path; the production hook invalidates the column.
        install(chunk,192,filled(PALETTE[1]));ClientSkySourceUpdates.invalidate(136,131);
        replace(chunk,64,air);
        check(ClientSkySourceUpdates.diagnostics().fullRebuilds()==count+1,"native change recalibrates");
        chunk=new LevelChunk(helper.getLevel(),new ChunkPos(136,131));
        replace(chunk,64,filled(PALETTE[1]));
        check(ClientSkySourceUpdates.diagnostics().fullRebuilds()==count+2,"new chunk identity recalibrates");
        var moving=Blocks.MOVING_PISTON.defaultBlockState();
        check(moving.getBlock().hasDynamicShape(),"fixture must exercise dynamic shape");
        var states=filled(PALETTE[0]);states[0]=moving;
        replace(chunk,80,states);replace(chunk,80,air);
        check(ClientSkySourceUpdates.diagnostics().dynamicFallbacks()==2,"both added and removed dynamic states use native full scan");
        ClientSkySourceUpdates.clear();replace(chunk,64,air);
        check(ClientSkySourceUpdates.diagnostics().fullRebuilds()==1,"connection reset drops proof");
        ClientSkySourceUpdates.clear();helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=120)
    public static void paired_native_source_scan_measurement(GameTestHelper helper) {
        measure(helper,"sparse-glass");
        measure(helper,"dense-solid");
        measure(helper,"below-roof");
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void no_skylight_dimension_keeps_native_source_semantics(GameTestHelper helper) {
        var level=helper.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        check(level!=null&&!level.dimensionType().hasSkyLight(),"native no-sky fixture");
        ClientSkySourceUpdates.clear();
        var chunk=new LevelChunk(level,new ChunkPos(140,131));
        replace(chunk,64,filled(PALETTE[1]));replace(chunk,80,filled(PALETTE[5]));
        replace(chunk,64,filled(PALETTE[0]));replace(chunk,80,filled(PALETTE[0]));
        ClientSkySourceUpdates.clear();helper.succeed();
    }

    private static void measure(GameTestHelper helper,String scenario) {
        var actual=new LevelChunk(helper.getLevel(),new ChunkPos(138,131));
        var full=new LevelChunk(helper.getLevel(),new ChunkPos(139,131));
        var glass=filled(PALETTE[2]);
        // Tall transparent structure: native full fill traverses the vertical span.
        for(int y=actual.getMinBuildHeight();y<actual.getMaxBuildHeight();y+=16){install(actual,y,glass);install(full,y,glass);}
        if(scenario.equals("below-roof")){
            int top=actual.getMaxBuildHeight()-16;var roof=filled(PALETTE[1]);install(actual,top,roof);install(full,top,roof);
        }
        ClientSkySourceUpdates.clear();ClientSkySourceUpdates.rebuild(actual);full.initializeLightSources();
        var times=new long[2][48];long checksum=0;
        for(int round=-96;round<48;round++) {
            int y=(round&1)==0?64:80;
            var states=glass.clone();
            // Sparse edit changes a single x/z column; use alternating heights.
            if((round&2)==0){
                if(scenario.equals("sparse-glass"))states[(5<<8)|(9<<4)|3]=PALETTE[1];
                else Arrays.fill(states,PALETTE[1]);
            }
            var before=ClientSectionReplacement.snapshot(actual.getSection(actual.getSectionIndex(y)).getStates());
            var diff=ClientSectionDifference.between(before,i->states[i]);
            install(actual,y,states);install(full,y,states);
            long a,b,start;
            // Alternate order to avoid systematically favouring the second path.
            if((round&1)==0){start=System.nanoTime();ClientSkySourceUpdates.afterReplacement(actual,y,diff,before);a=System.nanoTime()-start;
                start=System.nanoTime();full.initializeLightSources();b=System.nanoTime()-start;
            }else{start=System.nanoTime();full.initializeLightSources();b=System.nanoTime()-start;
                start=System.nanoTime();ClientSkySourceUpdates.afterReplacement(actual,y,diff,before);a=System.nanoTime()-start;}
            for(int x=0;x<16;x++)for(int z=0;z<16;z++){
                int value=actual.getSkyLightSources().getLowestSourceY(x,z);
                check(value==full.getSkyLightSources().getLowestSourceY(x,z),"paired native result");checksum+=value;
            }
            if(round>=0){times[0][round]=a;times[1][round]=b;}
        }
        RealityMod.LOGGER.info("SKY_SOURCE_PAIRED_NANOS scenario={} warmup=96 incremental={} full={} checksum={} diagnostics={}",
                scenario,Arrays.toString(times[0]),Arrays.toString(times[1]),checksum,ClientSkySourceUpdates.diagnostics());
        ClientSkySourceUpdates.clear();
    }
}

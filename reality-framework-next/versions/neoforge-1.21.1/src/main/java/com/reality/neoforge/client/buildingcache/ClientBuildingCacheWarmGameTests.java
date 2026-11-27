package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.BitSet;

/** Exercises the actual warm-cache eligibility against native section palettes. */
@GameTestHolder("reality_cache_match_qa")
@PrefixGameTestTemplate(false)
public final class ClientBuildingCacheWarmGameTests {
    private static void check(boolean condition,String message) {
        if(!condition)throw new GameTestAssertException(message);
    }

    private static LevelChunkSection section(BlockState state) {
        return new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY,state,
                PalettedContainer.Strategy.SECTION_STATES),null);
    }

    private static ClientBuildingCache.Warm warm(BlockState state,String name,int cells,BitSet managed) {
        var names = new String[4096];Arrays.fill(names,0,cells,name);
        var states = new BlockState[4096];Arrays.fill(states,0,cells,state);
        return new ClientBuildingCache.Warm(new BuildingCacheBlob(names,managed),states);
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void full_cache_match_requires_exact_current_palette_and_valid_use(GameTestHelper helper) {
        var managed = new BitSet(4096);managed.set(7);managed.set(4095);
        var air = Blocks.AIR.defaultBlockState();
        var full = warm(air,"minecraft:air",4096,managed);
        check(full.batchAir(),"full ordinary air may use the optional bounded lane");
        var current = section(air);
        check(full.matches(current,0,false),"full equal air can finish without per-cell writes");
        check(full.managed.equals(managed),"exact sparse ownership retained for a full section");
        check(!full.matches(current,1,false),"partially applied use keeps the normal completion path");
        check(!full.matches(current,0,true),"native-invalidated use cannot use whole-section shortcut");
        check(!full.matches(section(Blocks.CAVE_AIR.defaultBlockState()),0,false),"different air state must be restored exactly");
        check(!full.matches(section(Blocks.STONE.defaultBlockState()),0,false),"old building blocks must still be cleared");
        current.setBlockState(1,2,3,Blocks.STONE.defaultBlockState());
        check(!full.matches(current,0,false),"one stale block prevents skipping the full section");
        var sparse = warm(air,"minecraft:air",4095,new BitSet());
        check(!sparse.batchAir(),"partial air must not enter the larger receiver lane");
        check(!sparse.matches(section(air),0,false),"partial coverage cannot replace ownership for a whole section");
        var solid = warm(Blocks.STONE.defaultBlockState(),"minecraft:stone",4096,new BitSet());
        check(!solid.batchAir(),"a non-air batch must repair through the ordinary route");
        check(solid.matches(section(Blocks.STONE.defaultBlockState()),0,false),"equal solid states also avoid unchanged writes");
        check(!solid.matches(section(air),0,false),"current air still receives a new solid building");
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void background_difference_reads_snapshot_and_exact_state_identity(GameTestHelper helper) {
        var live=section(Blocks.STONE.defaultBlockState()).getStates();var snapshot=live.copy();
        live.set(0,0,0,Blocks.GLASS.defaultBlockState());
        var changed=ClientSectionDifference.between(snapshot,i->i%11==0?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState());
        for(int i=0;i<4096;i++)check(changed.get(i)==(i%11!=0),"diff must use owned snapshot, not later native palette changes");
        check(live.get(0,0,0)==Blocks.GLASS.defaultBlockState(),"pure comparison never writes native data");
        var air=section(Blocks.AIR.defaultBlockState()).getStates();
        check(ClientSectionDifference.between(air,i->Blocks.CAVE_AIR.defaultBlockState()).cardinality()==4096,"air variants remain distinct");
        helper.succeed();
    }

    @GameTest(template="empty",timeoutTicks=40)
    public static void resolved_palette_preserves_sparse_and_mixed_cells_with_less_retained_memory(GameTestHelper helper)throws Exception {
        var names=new String[4096];var states=new BlockState[4096];var managed=new BitSet(4096);
        for(int i=0;i<4096;i++) {
            names[i]=i%7==0?"minecraft:stone":"minecraft:air";
            states[i]=i%7==0?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState();
            if(i%3==0)managed.set(i);
        }
        var full=new ClientBuildingCache.Warm(new BuildingCacheBlob(names,managed),states);
        check(full.palette.length==3,"resolved cache retains two states plus absent sentinel, not 4096 references");
        for(int i=0;i<4096;i++)check(full.state(i)==states[i],"mixed palette preserves exact cell identities");
        check(full.uniformState==null&&full.preparedSection!=null,"mixed snapshot still prepares on background path");
        long previousEstimate=full.blob.estimatedBytes()+17024+full.preparedSection.estimatedBytes();
        check(full.heightIndex!=null,"complete snapshots own their derived height index");
        long summaryBytes=full.heightIndex.estimatedBytes();
        check(previousEstimate-(full.bytes()-summaryBytes)>16000,"reference reduction still avoids at least 16 KB before the separately budgeted index");
        check(full.bytes()==full.blob.estimatedBytes()+640+CachePersistenceReceipt.ESTIMATED_BYTES+full.palette.length*8L+full.preparedSection.estimatedBytes()+summaryBytes,"height summaries and persistence receipts are charged to the shared cache budget");
        var ctor=ClientBuildingCache.Warm.class.getDeclaredConstructor(BuildingCacheBlob.class,BlockState[].class,boolean.class,byte[].class,String.class);ctor.setAccessible(true);
        var hash=BuildingCacheBlob.hash(full.blob.encode());
        var restored=ctor.newInstance(full.blob,full.palette,true,full.heightIndex.encode(hash),hash);
        check(restored.heightIndexLoaded,"matching persisted heights are reused during actual Warm preparation");
        for(int type=0;type<4;type++)for(int x=0;x<16;x++)for(int z=0;z<16;z++)check(restored.heightIndex.top(type,x,z)==full.heightIndex.top(type,x,z),"restored summary preserves every native predicate column");
        names[0]=null;states[0]=null;managed.clear(0);
        var partial=new ClientBuildingCache.Warm(new BuildingCacheBlob(names,managed),states);
        check(partial.state(0)==null&&partial.preparedSection==null,"absent cells remain absent and cannot use whole-section path");
        for(int i=1;i<4096;i++)check(partial.state(i)==states[i],"sparse resolved palette preserves all present states");
        helper.succeed();
    }
}

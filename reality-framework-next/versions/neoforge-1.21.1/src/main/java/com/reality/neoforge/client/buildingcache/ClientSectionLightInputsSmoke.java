package com.reality.neoforge.client.buildingcache;

import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.lighting.LightEngine;

/** Optical-input contract exercised by the opt-in native building client smoke. */
public final class ClientSectionLightInputsSmoke {
    private ClientSectionLightInputsSmoke() {}

    public static void verify(BlockGetter world, BlockPos origin) {
        var air = Blocks.AIR.defaultBlockState();
        var iron = Blocks.IRON_BLOCK.defaultBlockState();
        var gold = Blocks.GOLD_BLOCK.defaultBlockState();
        var stairs = Blocks.OAK_STAIRS.defaultBlockState();
        var scaffold = Blocks.SCAFFOLDING.defaultBlockState();
        var snapshot = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, air, PalettedContainer.Strategy.SECTION_STATES);
        // Compare the cached canonical-air baseline with the existing snapshot diff,
        // including visually empty but distinct cave air and a world-dependent state.
        BlockState[] pattern = {air, iron, stairs, Blocks.CAVE_AIR.defaultBlockState(), scaffold};
        String[] names = new String[4096];
        for (int i = 0; i < names.length; i++)
            names[i] = net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(pattern[i % pattern.length]);
        var blob = new com.reality.common.creator.building.cache.BuildingCacheBlob(names, new java.util.BitSet());
        var palette = new BlockState[blob.palette().size() + 1];
        for (int i = 0; i < pattern.length; i++) palette[blob.paletteIndex(i)] = pattern[i];
        var airPlan = ClientSectionDifference.fromAir(blob, palette);
        if (!airPlan.equals(ClientSectionDifference.prepare(snapshot, i -> pattern[i % pattern.length])))
            throw new AssertionError("Canonical-air fast path differs from live snapshot comparison");
        snapshot.set(0,1,0,iron);
        BlockState[] cases = {iron,gold,stairs,scaffold,air};
        var plan = ClientSectionDifference.prepare(snapshot, i -> i < cases.length ? cases[i] : air);
        if (plan.changed().cardinality() != 4 || plan.needsWorld().cardinality() != 1 || !plan.needsWorld().get(3))
            throw new AssertionError("Iron, gold and stairs have state-only optics; scaffolding requires the live world");
        for (int i = 0; i < 4096; i++) {
            var pos = origin.offset(i >> 8, i & 15, i >> 4 & 15);
            var from = snapshot.get(i >> 8, i & 15, i >> 4 & 15);
            var to = i < cases.length ? cases[i] : air;
            boolean expected = LightEngine.hasDifferentLightProperties(world, pos, from, to);
            boolean actual = plan.checkLight().get(i) || (plan.needsWorld().get(i)
                    && LightEngine.hasDifferentLightProperties(world, pos, from, to));
            if (expected != actual) throw new AssertionError("Light notification differs at " + pos);
        }
        RealityMod.LOGGER.info("CLIENT_SECTION_LIGHT_INPUTS_PASS positions=4096 staticPairs=3 livePairs=1");
    }
}

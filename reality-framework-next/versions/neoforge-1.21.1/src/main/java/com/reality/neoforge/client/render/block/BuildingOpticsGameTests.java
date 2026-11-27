package com.reality.neoforge.client.render.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.lighting.LightEngine;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("reality_block_ring_qa")
@PrefixGameTestTemplate(false)
public final class BuildingOpticsGameTests {
    @GameTest(template="empty", timeoutTicks=100)
    public static void sparseOpticsMatchNativeInputs(GameTestHelper helper) {
        var shapeFree = Blocks.GLASS.defaultBlockState();
        var level = EmptyBlockGetter.INSTANCE;
        for (int emission = 0; emission <= 15; emission++) {
            for (int loss : new int[]{0, 1, 15}) {
                var value = BuildingLightOptics.equivalent(shapeFree, loss, emission, emission);
                if (loss == 15 && emission != 0 && emission != 15) {
                    helper.assertTrue(value == null, "Unrepresentable opaque emission must remain live");
                    continue;
                }
                helper.assertTrue(value != null && value.getLightEmission(level, BlockPos.ZERO) == emission,
                        "Wrong light source for emission " + emission);
                helper.assertTrue(Math.max(1,value.getLightBlock(level,BlockPos.ZERO)) == Math.max(1,loss),
                        "Wrong native propagation attenuation");
                for (var face : Direction.values())
                    helper.assertTrue(LightEngine.getOcclusionShape(level,BlockPos.ZERO,value,face).isEmpty(),
                            "Surrogate changed a propagation face");
            }
        }
        helper.assertTrue(BuildingLightOptics.equivalent(shapeFree, 0, 0, 7) == null, "Different world/chunk source discovery");
        helper.assertTrue(BuildingLightOptics.equivalent(shapeFree, 3, 0, 0) == null, "Unsupported attenuation");
        helper.assertTrue(BuildingLightOptics.equivalent(Blocks.OAK_STAIRS.defaultBlockState(),1,0,0) == null,
                "A shape-occluding stair cannot be taken as air");
        helper.succeed();
    }
}

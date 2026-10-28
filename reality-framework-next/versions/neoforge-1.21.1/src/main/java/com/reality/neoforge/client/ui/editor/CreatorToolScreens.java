package com.reality.neoforge.client.ui.editor;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Loaded only through the tool's physical/logical client guard. */
public final class CreatorToolScreens {
    public static void target(BlockPos pos, BlockState state) {
        var mc = Minecraft.getInstance();
        mc.tell(() -> mc.setScreen(new com.reality.neoforge.client.ui.player.RealityPlayerScreen()));
    }
    public static void global() {
        var mc = Minecraft.getInstance();
        mc.tell(() -> mc.setScreen(new com.reality.neoforge.client.ui.player.RealityPlayerScreen()));
    }
    public static void studio() {
        var mc = Minecraft.getInstance();
        mc.tell(() -> mc.setScreen(new com.reality.neoforge.client.ui.player.RealityPlayerScreen()));
    }
    public static void entity(LivingEntity entity) {
        var mc = Minecraft.getInstance();
        mc.tell(() -> mc.setScreen(new com.reality.neoforge.client.ui.player.RealityPlayerScreen()));
    }
}

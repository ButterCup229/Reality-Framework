package com.reality.neoforge.mixin;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(BlockItem.class)
public interface BuildingBlockItemAccess {
    @Invoker("getPlacementState") BlockState reality$placementState(BlockPlaceContext context);
    @Invoker("placeBlock") boolean reality$placeBlock(BlockPlaceContext context,BlockState state);
}

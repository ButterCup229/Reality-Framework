package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.reality.neoforge.item.blueprint.BlueprintStacks;
import com.reality.neoforge.item.blueprint.BlueprintStackTransfer;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.Set;

/** Keep the native drag preview arithmetic consistent with authoritative menu distribution. */
@Mixin(AbstractContainerScreen.class)
public abstract class BlueprintStackScreenMixin {
    @WrapOperation(method={"renderSlot", "recalculateQuickCraftRemaining"}, at=@At(value="INVOKE",
        target="Lnet/minecraft/world/inventory/AbstractContainerMenu;getQuickCraftPlaceCount(Ljava/util/Set;ILnet/minecraft/world/item/ItemStack;)I"))
    private int reality$previewShare(Set<Slot> slots, int type, ItemStack stack, Operation<Integer> original, @Local Slot slot) {
        int share = original.call(slots, type, stack);
        return BlueprintStacks.extended(stack) ? BlueprintStackTransfer.dragAddition(slot, stack, share) : share;
    }
}

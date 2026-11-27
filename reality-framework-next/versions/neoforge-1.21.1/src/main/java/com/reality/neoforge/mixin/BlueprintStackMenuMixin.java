package com.reality.neoforge.mixin;

import com.reality.neoforge.item.blueprint.BlueprintStacks;
import com.reality.neoforge.item.blueprint.BlueprintStackTransfer;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Set;

@Mixin(AbstractContainerMenu.class)
public abstract class BlueprintStackMenuMixin {
    @Shadow @Final public NonNullList<Slot> slots;
    @Shadow private int quickcraftStatus;
    @Shadow private int quickcraftType;
    @Shadow @Final private Set<Slot> quickcraftSlots;
    @Shadow protected abstract void resetQuickCraft();

    @Inject(method="moveItemStackTo", at=@At("HEAD"), cancellable=true)
    private void reality$move(ItemStack stack, int start, int end, boolean reverse, CallbackInfoReturnable<Boolean> result) {
        if (BlueprintStacks.extended(stack)) result.setReturnValue(BlueprintStackTransfer.move(slots, stack, start, end, reverse));
    }

    @Inject(method="canItemQuickReplace", at=@At("HEAD"), cancellable=true)
    private static void reality$sum(Slot slot, ItemStack stack, boolean sizes, CallbackInfoReturnable<Boolean> result) {
        if (!BlueprintStacks.extended(stack)) return;
        result.setReturnValue(slot == null || !slot.hasItem()
            || ItemStack.isSameItemSameComponents(stack, slot.getItem())
            && (long) slot.getItem().getCount() + (sizes ? 0 : stack.getCount()) <= stack.getMaxStackSize());
    }

    @Inject(method="getQuickCraftPlaceCount", at=@At("HEAD"), cancellable=true)
    private static void reality$exactShare(Set<Slot> slots, int type, ItemStack stack, CallbackInfoReturnable<Integer> result) {
        // Float division rounds large counts upwards and can manufacture items when split across slots.
        if (type == 0 && !slots.isEmpty() && BlueprintStacks.extended(stack)) result.setReturnValue(stack.getCount() / slots.size());
    }

    @Inject(method="doClick", at=@At("HEAD"), cancellable=true)
    private void reality$finishDrag(int slotId, int button, ClickType type, Player player, CallbackInfo result) {
        var menu = (AbstractContainerMenu) (Object) this;
        if (type != ClickType.QUICK_CRAFT || quickcraftStatus != 1
                || AbstractContainerMenu.getQuickcraftHeader(button) != 2
                || quickcraftSlots.size() <= 1 || !BlueprintStacks.extended(menu.getCarried())) return;
        // Only the validated final distribution changes. Vanilla still owns gesture setup, slot selection,
        // creative permissions, single-slot clicks and the rest of the menu interaction lifecycle.
        BlueprintStackTransfer.distribute(menu, quickcraftSlots, quickcraftType);
        resetQuickCraft();
        result.cancel();
    }
}

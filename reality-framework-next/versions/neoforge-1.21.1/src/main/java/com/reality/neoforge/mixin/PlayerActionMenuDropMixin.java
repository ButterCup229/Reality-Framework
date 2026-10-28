package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Slot throws and cursor throws are rejected before any split/safeTake. Death is untouched. */
@Mixin(AbstractContainerMenu.class)
public abstract class PlayerActionMenuDropMixin {
    @Inject(method="clicked",at=@At("HEAD"),cancellable=true)
    private void reality$drop(int slot,int button,ClickType type,Player player,CallbackInfo ci){
        var menu=(AbstractContainerMenu)(Object)this;
        if((type==ClickType.PICKUP||type==ClickType.QUICK_MOVE)&&slot==-999
                &&!PlayerActions.canDrop(player,menu.getCarried()))ci.cancel();
        else if(type==ClickType.THROW&&menu.getCarried().isEmpty()&&slot>=0&&slot<menu.slots.size()
                &&!PlayerActions.canDrop(player,menu.getSlot(slot).getItem()))ci.cancel();
    }
}

package com.reality.neoforge.mixin;
import com.reality.neoforge.item.blueprint.BlueprintStacks;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Container.class)
public interface BlueprintStackContainerMixin {
    @Inject(method="getMaxStackSize(Lnet/minecraft/world/item/ItemStack;)I",at=@At("RETURN"),cancellable=true)
    private void reality$capacity(ItemStack stack,CallbackInfoReturnable<Integer> cir){
        // A smaller explicit machine capacity remains authoritative.
        if(((Container)this).getMaxStackSize()==99&&BlueprintStacks.extended(stack))cir.setReturnValue(stack.getMaxStackSize());
    }
}

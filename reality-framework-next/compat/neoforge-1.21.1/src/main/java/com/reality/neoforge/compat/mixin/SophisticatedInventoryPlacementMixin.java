package com.reality.neoforge.compat.mixin;

import com.reality.neoforge.creator.content.NativeObjectBindings;
import com.reality.neoforge.compat.SophisticatedBuildingInventoryCompat;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A bound instance is moved, even in creative. Unbound creative backpacks retain
 * SBP's own clone behavior; no general backpack recipe or storage code is replaced. */
@Pseudo @Mixin(targets="net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItem",remap=false)
public abstract class SophisticatedInventoryPlacementMixin {
    @Inject(method="getBackpackCopy",at=@At("HEAD"),cancellable=true)
    private void reality$moveInstance(Player player,Level level,ItemStack stack,CallbackInfoReturnable<ItemStack> ci){
        if(level instanceof ServerLevel server&&NativeObjectBindings.bound(server,stack))ci.setReturnValue(stack.copy());
    }
    @Inject(method="tryPlace",at=@At("RETURN"))
    private void reality$placed(Player player,Direction direction,BlockPlaceContext context,CallbackInfoReturnable<InteractionResult> ci){
        if(!ci.getReturnValue().consumesAction()||!(context.getLevel() instanceof ServerLevel level))return;
        var entity=level.getBlockEntity(context.getClickedPos());if(!SophisticatedBuildingInventoryCompat.supports(entity))return;
        var placed=SophisticatedBuildingInventoryCompat.nativeStack(entity);NativeObjectBindings.placed(level,context.getClickedPos(),placed);
        if(player!=null&&player.isCreative()&&NativeObjectBindings.bound(level,placed)){
            var held=context.getItemInHand();var from=SophisticatedBuildingInventoryCompat.nativeIdentity(held,false);var to=SophisticatedBuildingInventoryCompat.nativeIdentity(placed,false);
            if(from.isPresent()&&from.equals(to))held.shrink(1);
        }
    }
}

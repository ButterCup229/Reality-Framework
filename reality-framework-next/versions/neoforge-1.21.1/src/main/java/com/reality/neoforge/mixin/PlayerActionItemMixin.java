package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
public abstract class PlayerActionItemMixin {
    @Inject(method="use",at=@At("HEAD"),cancellable=true)
    private void reality$use(Level level,Player player,InteractionHand hand,CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir){
        var stack=(ItemStack)(Object)this;
        if(!PlayerActions.canStartUse(player,stack,hand))cir.setReturnValue(InteractionResultHolder.fail(stack));
    }
    @Inject(method={"useOn","onItemUseFirst"},at=@At("HEAD"),cancellable=true)
    private void reality$useOn(UseOnContext context,CallbackInfoReturnable<InteractionResult> cir){
        if(!PlayerActions.canUse(context.getPlayer(),(ItemStack)(Object)this))cir.setReturnValue(InteractionResult.PASS);
    }
    @Inject(method="finishUsingItem",at=@At("HEAD"),cancellable=true)
    private void reality$consume(Level level,net.minecraft.world.entity.LivingEntity entity,CallbackInfoReturnable<ItemStack> cir){
        var stack=(ItemStack)(Object)this;
        if(entity instanceof Player player&&!PlayerActions.canContinueUse(player,stack)){player.stopUsingItem();cir.setReturnValue(stack);}
    }
}

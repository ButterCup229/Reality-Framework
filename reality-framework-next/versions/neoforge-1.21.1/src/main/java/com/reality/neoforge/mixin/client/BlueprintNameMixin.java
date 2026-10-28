package com.reality.neoforge.mixin.client;

import com.reality.neoforge.client.render.item.ClientBlueprintView;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Client-only display override; custom anvil names still take precedence. Never mutates stack data. */
@Mixin(ItemStack.class)
public abstract class BlueprintNameMixin {
    @Inject(method="getHoverName",at=@At("RETURN"),cancellable=true)
    private void reality$observerName(CallbackInfoReturnable<Component> cir){
        ItemStack stack=(ItemStack)(Object)this;
        if(!stack.has(DataComponents.CUSTOM_NAME))ClientBlueprintView.resolve(stack)
                .ifPresent(view->cir.setReturnValue(Component.literal(view.name())));
    }
}

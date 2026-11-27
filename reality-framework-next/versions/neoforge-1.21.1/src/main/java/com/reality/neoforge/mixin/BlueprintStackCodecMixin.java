package com.reality.neoforge.mixin;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.serialization.Codec;
import com.reality.neoforge.item.blueprint.BlueprintStackCodec;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
@Mixin(ItemStack.class)
public abstract class BlueprintStackCodecMixin {
    @ModifyExpressionValue(method="<clinit>",at=@At(value="INVOKE",target="Lcom/mojang/serialization/Codec;lazyInitialized(Ljava/util/function/Supplier;)Lcom/mojang/serialization/Codec;",ordinal=0))
    private static Codec<ItemStack> reality$counts(Codec<ItemStack> original){return BlueprintStackCodec.extend(original);}
}

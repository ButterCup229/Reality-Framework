package com.reality.neoforge.mixin.client;
import com.reality.neoforge.client.render.item.BlueprintVisualProjection;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
/** Standard ArmorItem appearances use the native material/trim layer, never a custom color patch. */
@Mixin(HumanoidArmorLayer.class)
public abstract class BlueprintArmorLayerMixin {
    @WrapOperation(method="renderArmorPiece(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;ILnet/minecraft/client/model/HumanoidModel;FFFFFF)V",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;getItemBySlot(Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack reality$armor(LivingEntity entity,EquipmentSlot slot,Operation<ItemStack> original){var source=original.call(entity,slot);var visual=BlueprintVisualProjection.project(source,ItemDisplayContext.GUI);if(visual!=source&&visual.getItem() instanceof ArmorItem armor&&armor.getEquipmentSlot()==slot)BlueprintVisualProjection.renderedArmor();return visual;}
}

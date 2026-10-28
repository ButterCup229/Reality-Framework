package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import com.reality.neoforge.item.blueprint.BlueprintItem;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Add authored weapon damage before vanilla cooldown, enchantment, critical, armor and mod hooks.
 * The modifier exists only while calculating this attack attribute, and is removed even on error. */
@Mixin(Player.class)
public abstract class BlueprintAttackMixin {
    @Unique private static final ResourceLocation reality$damage=ResourceLocation.fromNamespaceAndPath("reality","canvas_weapon_damage");

    /** One real attack can deliver several sweeping hits from the same held item. */
    @WrapMethod(method="attack")
    private void reality$settleActualTargets(net.minecraft.world.entity.Entity target,Operation<Void> original){
        com.reality.neoforge.item.blueprint.BlueprintEventTransaction.nativeAction(()->original.call(target));
    }

    @WrapOperation(method="attack",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/player/Player;getAttributeValue(Lnet/minecraft/core/Holder;)D",ordinal=0))
    private double reality$weaponDamage(Player player,Holder<Attribute> attribute,Operation<Double> original){
        var stack=player.getMainHandItem();var definition=BlueprintItem.definition(stack,player.level()).orElse(null);
        if(definition==null)return original.call(player,attribute);
        var damage=definition.resolve(new BlueprintContext(stack,player.level(),player,definition.references())).capabilities().attackDamage();
        var instance=player.getAttribute(attribute);
        if(damage==null||instance==null||instance.getModifier(reality$damage)!=null)return original.call(player,attribute);
        // UI damage is weapon damage including vanilla's one-point bare-hand base.
        instance.addTransientModifier(new AttributeModifier(reality$damage,damage-1,AttributeModifier.Operation.ADD_VALUE));
        try{return original.call(player,attribute);}finally{instance.removeModifier(reality$damage);}
    }
}

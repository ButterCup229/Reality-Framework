package com.reality.neoforge.mixin;
import com.reality.neoforge.item.blueprint.BlueprintPotionRuntime;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Entity.class)
public abstract class BlueprintPotionPersistenceMixin {
    @Inject(method="saveWithoutId",at=@At("HEAD"))
    private void reality$saveLivePotion(CompoundTag tag,CallbackInfoReturnable<CompoundTag> ci){BlueprintPotionRuntime.beforeSave((Entity)(Object)this);}
}

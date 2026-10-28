package com.reality.neoforge.mixin;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ItemEntity.class)
public interface ItemEntityDataAccessor {
    @Accessor("age")
    void reality$age(int age);

    @Accessor("DATA_ITEM")
    static EntityDataAccessor<ItemStack> reality$itemData(){throw new AssertionError("mixin not applied");}
}

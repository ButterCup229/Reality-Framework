package com.reality.neoforge.holder;

import com.reality.core.holder.VariableHolder;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.util.UUID;

/** A uniquely located original (or its checked lease). Never mint an identity or auto-bind values. */
public final class DeferredItemHolder {
    public static VariableHolder staged(ItemStack working,UUID expected) {return verified(working,expected);}
    public static VariableHolder verified(ItemStack working,UUID expected) {
        var data=working.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
        if(working.isEmpty()||working.getCount()!=1||working.getMaxStackSize()!=1||!data.hasUUID("reality:holder_id")||!data.getUUID("reality:holder_id").equals(expected))
            throw new IllegalArgumentException("已定位延迟物品的独立身份不一致");
        return new NeoForgeItemStackVariableHolder(working,expected.toString(),RealityMod.getInstance().getPlayerStateManager().getVariableRegistry()::find,true);
    }
    private DeferredItemHolder(){}
}

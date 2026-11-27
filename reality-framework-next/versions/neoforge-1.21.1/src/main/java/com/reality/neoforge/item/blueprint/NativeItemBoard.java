package com.reality.neoforge.item.blueprint;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** The registry selects the shape of the starting board. Only a stack carrying
 * an applied snapshot reference participates in the rule runtime. */
public final class NativeItemBoard {
    public static String board(ItemStack stack) {
        return "native-item-" + BuiltInRegistries.ITEM.getKey(stack.getItem());
    }

    public static UUID template(ItemStack stack) {
        return UUID.nameUUIDFromBytes(("reality:external-content:" + board(stack)).getBytes(StandardCharsets.UTF_8));
    }

    private NativeItemBoard() {}
}

package com.reality.neoforge.item.animation;

import com.mojang.authlib.GameProfile;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import software.bernie.geckolib.animatable.GeoItem;
import java.util.UUID;

@GameTestHolder("reality")
@PrefixGameTestTemplate(false)
public final class ItemAnimationGameTests {
    @GameTest(template="empty", batch="item_animation", timeoutTicks=40)
    public static void right_click_toggles_once_until_release(GameTestHelper h) {
        var player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "TimepieceUseQA"));
        var off = new ItemStack(RealityMod.TIMEPIECE.get());
        var main = new ItemStack(RealityMod.TIMEPIECE.get());
        player.setItemInHand(InteractionHand.OFF_HAND, off);
        player.setItemInHand(InteractionHand.MAIN_HAND, main);
        try {
            var result = player.gameMode.useItem(player, h.getLevel(), off, InteractionHand.OFF_HAND);
            check(result.consumesAction() && TimepieceItem.isOpen(off), "right click opens offhand");
            check(player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND, "hold is latched");
            for (int i=0; i<8; i++) {
                off.getItem().onUseTick(h.getLevel(), player, off, 72000-i);
                off.getItem().use(h.getLevel(), player, InteractionHand.OFF_HAND);
            }
            check(TimepieceItem.isOpen(off) && !TimepieceItem.isOpen(main), "holding does not toggle again or affect other hand");
            player.releaseUsingItem();
            check(TimepieceItem.isOpen(off), "release preserves open pose");
            player.gameMode.useItem(player, h.getLevel(), off, InteractionHand.OFF_HAND);
            check(!TimepieceItem.isOpen(off), "next click closes");
            player.releaseUsingItem();
            player.gameMode.useItem(player, h.getLevel(), main, InteractionHand.MAIN_HAND);
            check(TimepieceItem.isOpen(main) && !TimepieceItem.isOpen(off), "mainhand also toggles independently");
            check(off.getCount()==1 && main.getCount()==1, "using does not consume the item");
            h.succeed();
        } finally { player.releaseUsingItem(); player.discard(); }
    }

    @GameTest(template="empty", batch="item_animation", timeoutTicks=40)
    public static void offhand_animation_bridge(GameTestHelper h) {
        var player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "AnimationQA"));
        var off = new ItemStack(RealityMod.TIMEPIECE.get());
        var main = new ItemStack(RealityMod.TIMEPIECE.get());
        player.setItemInHand(InteractionHand.OFF_HAND, off);
        player.setItemInHand(InteractionHand.MAIN_HAND, main);
        CustomData.update(DataComponents.CUSTOM_DATA, off, tag -> tag.putString("author_note", "keep"));
        try {
            ItemAnimationService.play(player, InteractionHand.OFF_HAND, "open");
            check(TimepieceItem.isOpen(off) && !TimepieceItem.isOpen(main), "only offhand opens");
            ItemAnimationService.play(player, InteractionHand.MAIN_HAND, "open");
            check(GeoItem.getId(off) != GeoItem.getId(main), "independent item identities");
            ItemAnimationService.play(player, InteractionHand.OFF_HAND, "activate");
            ItemAnimationService.play(player, InteractionHand.OFF_HAND, "stop");
            check(TimepieceItem.isOpen(off), "stop keeps resting pose");
            var restored = ItemStack.parse(h.getLevel().registryAccess(), off.save(h.getLevel().registryAccess())).orElseThrow();
            check(TimepieceItem.isOpen(restored), "pose survives serialization");
            check(restored.get(DataComponents.CUSTOM_DATA).copyTag().getString("author_note").equals("keep"), "unrelated custom data retained");
            ItemAnimationService.play(player, InteractionHand.OFF_HAND, "close");
            check(!TimepieceItem.isOpen(off) && TimepieceItem.isOpen(main), "close isolated from main hand");
            boolean rejected=false;
            try { ItemAnimationService.play(player, InteractionHand.OFF_HAND, "invalid"); }
            catch (IllegalArgumentException expected) { rejected=true; }
            check(rejected && !TimepieceItem.isOpen(off), "unknown animation rejected without mutation");
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STICK));
            rejected=false;
            try { ItemAnimationService.play(player, InteractionHand.OFF_HAND, "open"); }
            catch (IllegalArgumentException expected) { rejected=true; }
            check(rejected, "ordinary items rejected");
            h.succeed();
        } finally { player.discard(); }
    }
    private static void check(boolean value,String message) { if(!value)throw new AssertionError(message); }
}

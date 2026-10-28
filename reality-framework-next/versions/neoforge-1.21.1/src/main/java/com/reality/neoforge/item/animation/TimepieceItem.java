package com.reality.neoforge.item.animation;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.util.GeckoLibUtil;
import java.util.function.Consumer;

/** Animated timepiece: click to toggle optics; gameplay effects remain rule-driven. */
public final class TimepieceItem extends Item implements GeoItem {
    public static final String CONTROLLER = "mechanism";
    private static final String OPEN_KEY = "reality:timepiece_open";
    private static final RawAnimation CLOSED = RawAnimation.begin().thenLoop("animation.timepiece.idle_closed");
    private static final RawAnimation OPEN = RawAnimation.begin().thenLoop("animation.timepiece.idle_open");
    private static final RawAnimation CORE = RawAnimation.begin().thenLoop("animation.timepiece.core_spin");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public TimepieceItem(Properties properties) {
        super(properties);
        GeoItem.registerSyncedAnimatable(this);
    }

    @Override public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level instanceof ServerLevel serverLevel) GeoItem.getOrAssignId(stack, serverLevel);
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isSpectator()) return InteractionResultHolder.pass(stack);
        // Latch the use until release, so holding the mouse does not repeatedly toggle.
        if (player.isUsingItem()) return InteractionResultHolder.consume(stack);
        if (player instanceof ServerPlayer serverPlayer)
            ItemAnimationService.play(serverPlayer, hand, isOpen(stack) ? "close" : "open");
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity entity) { return 72000; }
    @Override public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.NONE; }

    public static boolean isOpen(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBoolean(OPEN_KEY);
    }

    static void setOpen(ItemStack stack, boolean open) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, data -> data.putBoolean(OPEN_KEY, open));
    }

    @Override public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // Independent controller: the gyroscope keeps moving while mirrors open or close.
        controllers.add(new AnimationController<>(this, "core_motion", 0,
                state -> state.setAndContinue(CORE)));
        controllers.add(new AnimationController<>(this, CONTROLLER, 3, state -> {
            ItemStack stack = state.getData(DataTickets.ITEMSTACK);
            return state.setAndContinue(stack != null && isOpen(stack) ? OPEN : CLOSED);
        }).triggerableAnim("open", RawAnimation.begin().thenPlay("animation.timepiece.open"))
          .triggerableAnim("close", RawAnimation.begin().thenPlay("animation.timepiece.close"))
          .triggerableAnim("activate", RawAnimation.begin().thenPlay("animation.timepiece.activate")));
    }

    @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }
    @Override public boolean isPerspectiveAware() { return true; }

    // GeckoLib's lazy provider keeps client classes out of dedicated-server initialization.
    @Override public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        consumer.accept(new GeoRenderProvider() {
            private net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer renderer;
            @Override public net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer getGeoItemRenderer() {
                if (renderer == null) renderer = new com.reality.neoforge.client.render.item.TimepieceRenderer();
                return renderer;
            }
        });
    }
}

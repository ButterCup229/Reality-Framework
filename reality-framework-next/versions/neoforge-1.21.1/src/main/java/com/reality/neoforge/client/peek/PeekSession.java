package com.reality.neoforge.client.peek;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.reality.core.rule.context.PreviewEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.rule.model.VariableTargetType;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.animation.TimepieceItem;
import com.reality.neoforge.client.state.ClientObserverStateCache;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.LinkedHashMap;
import java.util.Map;

/** Read-only alternate view. Published sources are server-authorised; manual overrides remain a creator experiment. */
@EventBusSubscriber(modid = RealityMod.MOD_ID, value = Dist.CLIENT)
public final class PeekSession {
    static boolean enabled, hand, demo, timepiece;
    private static boolean previouslyOpen;
    private static boolean autoMountSuppressed;
    static String dimension;
    static Vec3 center, right, normal;
    static final Map<VariableReference, Double> overrides = new LinkedHashMap<>();
    static int renderDistance() { return PeekViewVolume.distanceBlocks(Minecraft.getInstance().options.getEffectiveRenderDistance()); }
    static double halfWindow(){return PublishedPeek.active()?.5:1.2;}

    @SubscribeEvent public static void commands(RegisterClientCommandsEvent event) {
        var root = Commands.literal("realitypeek");
        root.then(Commands.literal("status").executes(c -> { message((enabled ? "已启用" : "已关闭")
                + (demo ? "，演示配置；" : "，规则预览，预览数值 " + overrides.size() + " 项；") + PeekRenderer.status()); return 1; }));
        root.then(Commands.literal("off").executes(c -> { reset(); message("窥视测试已关闭，真实数值和世界未修改。"); return 1; }));
        root.then(Commands.literal("demo").executes(c -> start(false, true)));
        root.then(Commands.literal("demo_hand").executes(c -> start(true, true)));
        root.then(Commands.literal("timepiece").executes(c -> startTimepiece(false)));
        root.then(Commands.literal("demo_timepiece").executes(c -> startTimepiece(true)));
        root.then(Commands.literal("window").executes(c -> start(false, false)));
        root.then(Commands.literal("hand").executes(c -> start(true, false)));
        root.then(Commands.literal("set").then(Commands.argument("reference", StringArgumentType.word())
                .then(Commands.argument("value", DoubleArgumentType.doubleArg()).executes(c -> {
                    if (!allowed()) return 0;
                    try {
                        var ref = VariableReference.parse(StringArgumentType.getString(c, "reference"));
                        double value = DoubleArgumentType.getDouble(c, "value");
                        if (!Double.isFinite(value)) throw new IllegalArgumentException("数值必须有限");
                        overrides.put(ref, value);
                        // In this block-view context observer and self are the same player. Other subjects stay separate.
                        if (ref.targetType() == VariableTargetType.PLAYER_SELF) overrides.put(VariableReference.observer(ref.variableId()), value);
                        if (ref.targetType() == VariableTargetType.OBSERVER) overrides.put(VariableReference.player(ref.variableId()), value);
                        PeekRenderer.invalidate();
                        message("仅窥视画面：" + ref + " = " + value + "。可继续 set 添加多项，off 清除。");
                        return 1;
                    } catch (IllegalArgumentException ex) { message("无效引用：" + ex.getMessage()); return 0; }
                }))));
        event.getDispatcher().register(root);
    }
    static boolean allowed() {
        var mc = Minecraft.getInstance();
        // Deliberately restrict the prototype to creative single-player. Publishing needs a server-authorized profile.
        if (mc.player == null || !mc.hasSingleplayerServer() || !mc.player.isCreative()) {
            message("手动窥视测试指令仅限单人创造；普通玩家请使用创作者已发布的窥视物品或方块。"); return false;
        }
        return true;
    }
    static int start(boolean handheld, boolean demonstration) {
        if (!allowed()) return 0;
        var mc = Minecraft.getInstance();
        timepiece = false; hand = handheld; demo = demonstration; enabled = true;
        autoMountSuppressed=false;
        dimension = mc.level.dimension().location().toString();
        normal = Vec3.atLowerCornerOf(mc.player.getDirection().getNormal());
        right = new Vec3(-normal.z, 0, normal.x);
        center = mc.player.getEyePosition().add(normal.scale(3));
        PeekRenderer.invalidate();
        message((hand ? "手持望远镜时显示窥视区域" : "已在前方三格建立临时窥视窗口") +
                (demo ? "；窗口内草地/泥土显示为金块、石头显示为钻石块、生物显示为羊。" : "；按已发布规则和 set 的预览数值显示。") +
                " 窥视跟随游戏渲染距离（当前 " + renderDistance() + " 格），地形分段加载；/realitypeek status 查看进度，off 关闭。");
        return 1;
    }
    static boolean visible() {
        var mc = Minecraft.getInstance();
        if (!enabled) return false;
        if(PublishedPeek.hasSource())return PublishedPeek.active()&&mc.level!=null&&mc.player!=null&&mc.level.dimension().location().toString().equals(dimension)&&(!hand||mc.options.getCameraType().isFirstPerson());
        if (mc.level == null || mc.player == null || !mc.hasSingleplayerServer() || !mc.player.isCreative()
                || !mc.level.dimension().location().toString().equals(dimension)) { reset(); return false; }
        if (timepiece) return mc.options.getCameraType().isFirstPerson() && hasOpenTimepiece();
        return !hand || mc.options.getCameraType().isFirstPerson() &&
                (mc.player.getMainHandItem().is(Items.SPYGLASS) || mc.player.getOffhandItem().is(Items.SPYGLASS));
    }
    private static boolean hasOpenTimepiece() {
        var player = Minecraft.getInstance().player;
        if (player == null) return false;
        for (var stack : java.util.List.of(player.getMainHandItem(), player.getOffhandItem()))
            if (stack.getItem() instanceof TimepieceItem && TimepieceItem.isOpen(stack)) return true;
        return false;
    }
    static int startTimepiece(boolean demonstration) {
        if (!allowed()) return 0;
        hand = true; timepiece = true; demo = demonstration; enabled = true;
        autoMountSuppressed=false;
        dimension = Minecraft.getInstance().level.dimension().location().toString();
        PeekRenderer.invalidate();
        message(demo ? "展开怀表显示窥视演示：草地/泥土为金块，石头为钻石块，生物为羊。"
                : "怀表显示规则预览；未设置不同条件时，镜内外可能相同。/realitypeek demo_timepiece 可检查金块/羊的演示效果。");
        return 1;
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        PublishedPeek.tick();
        var mc = Minecraft.getInstance();
        boolean open = hasOpenTimepiece();
        if (!PublishedPeek.active() && !autoMountSuppressed && open && !previouslyOpen && mc.hasSingleplayerServer() && mc.player.isCreative()) {
            if (!enabled) startTimepiece(false);
            else if (!timepiece) {
                // Preserve the existing preview's overrides and demonstration choice when mounting it.
                hand = true; timepiece = true; PeekRenderer.invalidate();
            }
        }
        previouslyOpen = open;
    }
    public static boolean timepieceVisible() { return timepiece && visible(); }
    static PreviewEvaluationContext context() {
        var mc = Minecraft.getInstance();
        var base = SimpleEvaluationContext.builder(mc.player.getUUID()).withGameTime(mc.level.getGameTime())
                .withLightLevel(mc.level.getMaxLocalRawBrightness(mc.player.blockPosition()));
        ClientObserverStateCache.getInstance().getSnapshot().forEach((id, value) -> {
            base.withVariable(VariableReference.player(id), value);
            base.withVariable(VariableReference.observer(id), value);
        });
        return new PreviewEvaluationContext(base.build(), overrides);
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { PublishedPeek.clear();reset(); previouslyOpen = false; autoMountSuppressed=false; }
    static void resetPublished(){enabled=false;overrides.clear();PeekRenderer.clear();}
    public static void reset() { enabled = false; autoMountSuppressed=true; overrides.clear(); PeekRenderer.clear(); }
    static void message(String text) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(Component.literal(text), false);
    }
}


package com.reality.neoforge.item.reality;

import com.reality.core.realityitem.*;
import com.reality.core.rule.condition.*;
import com.reality.core.rule.model.*;
import com.reality.core.id.VariableId;
import com.reality.core.action.ActionType;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/** Validate before touching disk, registry, or player inventory. */
public final class RealityItemSaveValidation {
    public static void validate(RealityItemDefinition definition) {
        requireItem(definition.defaultCarrier()); visual(definition.defaultVisual()); behavior(definition.defaultBehavior());
        for (var rule : definition.rules()) {
            condition(rule.condition(),0); rule.visualOverride().ifPresent(RealityItemSaveValidation::visual);
            rule.behaviorOverride().ifPresent(RealityItemSaveValidation::behavior);
        }
    }
    private static void requireItem(TargetKey key) {
        var id = ResourceLocation.parse(key.asString());
        if (!BuiltInRegistries.ITEM.containsKey(id) || BuiltInRegistries.ITEM.get(id) == net.minecraft.world.item.Items.AIR)
            throw new IllegalArgumentException("物品载体不存在: " + key);
    }
    private static void visual(RealityItemVisual v) { v.displayCarrier().ifPresent(RealityItemSaveValidation::requireItem); }
    private static void variable(VariableId id) {
        if (RealityMod.getInstance().getPlayerStateManager().getVariableRegistry().find(id).isEmpty()) throw new IllegalArgumentException("变量未定义: " + id);
    }
    private static void reference(VariableReference ref) {
        variable(ref.variableId());
        if (!java.util.Set.of(VariableTargetType.OBSERVER,VariableTargetType.PLAYER_SELF,VariableTargetType.EXECUTOR).contains(ref.targetType()))
            throw new IllegalArgumentException("当前物品条件支持观察者/玩家/执行者变量；其他主体尚未接入物品显示同步");
    }
    private static void condition(Condition c,int depth) {
        if (depth > 16) throw new IllegalArgumentException("物品条件嵌套过深");
        if (c instanceof ComparisonCondition v) reference(v.variable());
        else if (c instanceof HasVariableCondition v) reference(v.variable());
        else if (c instanceof NotHasVariableCondition v) reference(v.variable());
        else if (c instanceof AndCondition a) { if (a.conditions().size() > 64) throw new IllegalArgumentException("条件过多"); a.conditions().forEach(v -> condition(v,depth+1)); }
        else if (c instanceof OrCondition a) { if (a.conditions().size() > 64) throw new IllegalArgumentException("条件过多"); a.conditions().forEach(v -> condition(v,depth+1)); }
        else if (c instanceof NotCondition n) condition(n.inner(),depth+1);
    }
    private static void behavior(RealityItemBehavior b) {
        b.placementBlock().ifPresent(k -> {
            if (!k.asString().equals("reality:reality_wall") && (!BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(k.asString()))
                    || BuiltInRegistries.BLOCK.get(ResourceLocation.parse(k.asString())) == net.minecraft.world.level.block.Blocks.AIR)) throw new IllegalArgumentException("放置方块不存在: " + k);
        });
        b.spawnEntity().ifPresent(k -> { if (!BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(k.asString()))) throw new IllegalArgumentException("召唤实体不存在: " + k); });
        for (var action : b.onUseActions()) {
            if (action.type().isVariableAction()) variable(VariableId.parse(action.key()));
            if (action.type() == ActionType.POTION_BUFF) {
                if (!BuiltInRegistries.MOB_EFFECT.containsKey(ResourceLocation.parse(action.key())) || action.numberValue() < 1 || action.numberValue() > Integer.MAX_VALUE)
                    throw new IllegalArgumentException("药水效果或时长无效");
                int amp = action.textValue() == null ? 0 : Integer.parseInt(action.textValue());
                if (amp < 0 || amp > 255) throw new IllegalArgumentException("药水等级超限");
            }
            if ((action.type() == ActionType.HEAL || action.type() == ActionType.DAMAGE) && (action.numberValue() <= 0 || action.numberValue() > Float.MAX_VALUE)) throw new IllegalArgumentException("伤害/恢复量超限");
        }
    }
}

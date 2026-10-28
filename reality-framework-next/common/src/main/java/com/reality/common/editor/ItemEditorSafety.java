package com.reality.common.editor;

import com.reality.core.realityitem.*;
import com.reality.core.rule.condition.*;
import com.reality.core.action.*;
import com.reality.core.id.VariableId;
import java.util.List;

/** Shared quick-editor boundaries: never flatten configurations the form cannot represent. */
public final class ItemEditorSafety {
    public static RealityItemBehavior consume(String variable, double delta) {
        return RealityItemBehavior.consume(0,List.of(ActionDefinition.addVariable(VariableId.parse(variable),delta)));
    }
    public static double finite(String text) {
        double value = Double.parseDouble(text.trim());
        if (!Double.isFinite(value)) throw new IllegalArgumentException("数值必须有限");
        return value;
    }
    public static void requireEditable(RealityItemDefinition def, boolean studio) {
        behavior(def.defaultBehavior());
        if (def.defaultVisual().displayCarrier().isPresent() && !def.defaultVisual().displayCarrier().get().equals(def.defaultCarrier())) fail();
        for (var r : def.rules()) {
            if (!(r.condition() instanceof ComparisonCondition) && !(studio && (r.condition() instanceof HasVariableCondition || r.condition() instanceof NotHasVariableCondition || r.condition() instanceof PlayerIdentityCondition))) fail();
            if (r.behaviorOverride().isEmpty() || r.visualOverride().isEmpty() || r.visualOverride().get().displayCarrier().isEmpty()) fail();
            behavior(r.behaviorOverride().orElseThrow());
        }
    }
    private static void behavior(RealityItemBehavior b) {
        if (b.useType() == RealityItemUseType.CUSTOM) fail();
        if (!b.onUseActions().isEmpty() && (b.useType() != RealityItemUseType.CONSUME || b.consumptionSanityDelta() != 0
                || b.onUseActions().size() != 1 || b.onUseActions().getFirst().type() != ActionType.ADD_VARIABLE)) fail();
    }
    private static void fail() { throw new IllegalArgumentException("此物品含高级动作、复合条件或继承配置，快捷表单不能无损编辑，请编辑原 JSON"); }
}

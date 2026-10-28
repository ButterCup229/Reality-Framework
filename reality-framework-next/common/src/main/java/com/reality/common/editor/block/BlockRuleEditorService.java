package com.reality.common.editor.block;

import com.reality.common.editor.entity.EntityRuleEditorService;
import com.reality.core.rule.condition.*;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Owns only block-editor stages, not generic rules on the same target. */
public final class BlockRuleEditorService {
    public static final int MAX_STAGES = 32;
    public record Stage(String variable, String op, double threshold, String block, int priority) {
        public Stage {
            Objects.requireNonNull(variable); Objects.requireNonNull(op); Objects.requireNonNull(block);
            if (variable.length() > 128 || op.length() > 32 || block.length() > 128) throw new IllegalArgumentException("阶段文本过长");
            EntityRuleEditorService.parseReference(variable);
            ComparisonOperator.valueOf(op);
            if (!Double.isFinite(threshold)) throw new IllegalArgumentException("阈值必须是有限数值");
            TargetKey.parse(block);
        }
    }
    public static String prefix(TargetSelector target) {
        if (target.scope() != TargetScope.INSTANCE) throw new IllegalArgumentException("请选择具体方块");
        return "block_editor_" + UUID.nameUUIDFromBytes(target.key().asString().getBytes(StandardCharsets.UTF_8)) + "_s";
    }
    public static boolean owns(RuleDefinition rule, TargetSelector target, String legacyPrefix) {
        if (!rule.target().equals(target) || !rule.id().namespace().equals("reality")) return false;
        return indexed(rule.id().path(), prefix(target)) || indexed(rule.id().path(), legacyPrefix);
    }
    private static boolean indexed(String path, String prefix) {
        return path.startsWith(prefix) && path.substring(prefix.length()).matches("[0-9]+");
    }
    public static List<Stage> read(TargetSelector target, String legacyPrefix, Collection<RuleDefinition> rules) {
        List<Stage> stages = new ArrayList<>();
        for (var r : rules.stream().filter(r -> owns(r, target, legacyPrefix)).sorted(Comparator.comparingInt(RuleDefinition::order)).toList()) {
            if (!(r.condition() instanceof ComparisonCondition c) || !r.enabled() || !r.actions().isEmpty()
                    || r.checkIntervalTicks() != 1 || r.cooldownTicks() != 0
                    || !r.propertyOverrides().keySet().equals(Set.of("visual_block"))
                    || !(r.propertyOverrides().get("visual_block") instanceof RulePropertyValue.Text t))
                throw new IllegalArgumentException("方块阶段含高级修改，请使用高级规则编辑器，快捷保存已阻止");
            stages.add(new Stage(c.variable().asString(), c.operator().name(), c.threshold(), t.value(), r.priority()));
        }
        if (stages.size() > MAX_STAGES) throw new IllegalArgumentException("阶段超过上限，请使用高级规则编辑器");
        return List.copyOf(stages);
    }
    public static List<RuleDefinition> compile(TargetSelector target, List<Stage> stages) {
        if (stages.size() > MAX_STAGES) throw new IllegalArgumentException("最多 32 个阶段");
        List<RuleDefinition> rules = new ArrayList<>();
        for (int i = 0; i < stages.size(); i++) {
            var s = stages.get(i);
            rules.add(new RuleDefinition(RuleId.of("reality", prefix(target) + i), "方块阶段 " + (i + 1), "",
                    target, s.priority(), i, 1, 0, true,
                    new ComparisonCondition(EntityRuleEditorService.parseReference(s.variable()), ComparisonOperator.valueOf(s.op()), s.threshold()),
                    Map.of("visual_block", RulePropertyValue.text(s.block())), List.of()));
        }
        return List.copyOf(rules);
    }
}

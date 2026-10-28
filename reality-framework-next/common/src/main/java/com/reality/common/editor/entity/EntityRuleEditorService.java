package com.reality.common.editor.entity;

import com.reality.common.entity.EntityRuleResolver;
import com.reality.core.entity.EntityAttitude;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.*;
import java.util.*;

/** Pure editor transaction preparation. No platform objects and no mutations during validation. */
public final class EntityRuleEditorService {
    public static final int MAX_STAGES = 32;

    public record Stage(String variable, String operator, double threshold,
                        String disguise, String name, Boolean glowing, Double maxHealth,
                        Double damageMultiplier, EntityAttitude attitude, Boolean interaction,
                        int priority, boolean enabled) {
        public Stage {
            Objects.requireNonNull(variable);
            Objects.requireNonNull(operator);
            Objects.requireNonNull(disguise);
            Objects.requireNonNull(name);
            if (variable.length() > 128 || operator.length() > 32
                    || disguise.length() > 128 || name.length() > 128) {
                throw new IllegalArgumentException("实体阶段文本超过长度限制");
            }
            parseReference(variable);
            ComparisonOperator.valueOf(operator);
            if (!Double.isFinite(threshold)) throw new IllegalArgumentException("阈值必须是有限数值");
            if (!disguise.isBlank()) TargetKey.parse(disguise);
            if (maxHealth != null && (!Double.isFinite(maxHealth) || maxHealth <= 0 || maxHealth > 1_000_000)) {
                throw new IllegalArgumentException("最大生命必须大于 0 且不超过 1000000");
            }
            if (damageMultiplier != null && (!Double.isFinite(damageMultiplier)
                    || damageMultiplier < 0 || damageMultiplier > 1000)) {
                throw new IllegalArgumentException("伤害倍率必须在 0 到 1000 之间");
            }
        }
    }

    public static VariableReference parseReference(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("请选择条件变量");
        // Namespaced IDs may contain a dot; only @ explicitly separates a subject.
        if (raw.contains("@")) return VariableReference.parse(raw.trim());
        return VariableReference.observer(VariableId.parse(raw.trim()));
    }

    public static String prefix(TargetSelector selector) {
        if (selector.scope() != TargetScope.INSTANCE && selector.scope() != TargetScope.TYPE) {
            throw new IllegalArgumentException("实体编辑仅支持指定个体或同类生物");
        }
        try {
            String identity = selector.scope().name() + ":" + selector.key().asString();
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "entity_editor_" + java.util.HexFormat.of().formatHex(hash) + "_stage_";
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static boolean owns(RuleDefinition rule, TargetSelector selector) {
        String prefix = prefix(selector);
        return rule.target().equals(selector) && rule.id().namespace().equals("reality")
                && rule.id().path().startsWith(prefix)
                && rule.id().path().substring(prefix.length()).matches("[0-9]+");
    }

    public static List<RuleDefinition> compile(TargetSelector selector, List<Stage> stages) {
        if (stages.size() > MAX_STAGES) throw new IllegalArgumentException("最多支持 " + MAX_STAGES + " 个阶段");
        String prefix = prefix(selector);
        List<RuleDefinition> result = new ArrayList<>();
        for (int i = 0; i < stages.size(); i++) {
            Stage s = stages.get(i);
            Map<String, RulePropertyValue> props = new LinkedHashMap<>();
            if (!s.disguise().isBlank()) props.put("visual_entity", RulePropertyValue.text(s.disguise()));
            if (!s.name().isBlank()) props.put("visual_name", RulePropertyValue.text(s.name()));
            if (s.glowing() != null) props.put("visual_glowing", RulePropertyValue.flag(s.glowing()));
            if (s.maxHealth() != null) props.put(EntityRuleResolver.MAX_HEALTH, RulePropertyValue.number(s.maxHealth()));
            if (s.damageMultiplier() != null) props.put(EntityRuleResolver.DAMAGE_MULTIPLIER, RulePropertyValue.number(s.damageMultiplier()));
            if (s.attitude() != null) props.put(EntityRuleResolver.ATTITUDE, RulePropertyValue.text(s.attitude().name()));
            if (s.interaction() != null) props.put(EntityRuleResolver.INTERACTION, RulePropertyValue.flag(s.interaction()));
            result.add(new RuleDefinition(RuleId.of("reality", prefix + i), "实体阶段 " + (i + 1), "",
                    selector, s.priority(), i, 1, 0, s.enabled(),
                    new ComparisonCondition(parseReference(s.variable()),
                            ComparisonOperator.valueOf(s.operator()), s.threshold()), props, List.of()));
        }
        return List.copyOf(result);
    }

    public static List<Stage> read(TargetSelector selector, Collection<RuleDefinition> rules) {
        List<Stage> result = new ArrayList<>();
        for (RuleDefinition r : rules.stream().filter(rule -> owns(rule, selector))
                .sorted(Comparator.comparingInt(RuleDefinition::order)).toList()) {
            if (!(r.condition() instanceof ComparisonCondition c) || !r.actions().isEmpty()
                    || r.checkIntervalTicks() != 1 || r.cooldownTicks() != 0
                    || !EntityRuleResolver.PROPERTIES.containsAll(r.propertyOverrides().keySet())) {
                throw new IllegalArgumentException("该目标含高级规则，请在高级规则编辑器中编辑");
            }
            Map<String, RulePropertyValue> p = r.propertyOverrides();
            result.add(new Stage(c.variable().asString(), c.operator().name(), c.threshold(),
                    text(p, "visual_entity"), text(p, "visual_name"), flag(p, "visual_glowing"),
                    number(p, EntityRuleResolver.MAX_HEALTH), number(p, EntityRuleResolver.DAMAGE_MULTIPLIER),
                    p.containsKey(EntityRuleResolver.ATTITUDE) ? EntityRuleResolver.attitude(p) : null,
                    flag(p, EntityRuleResolver.INTERACTION), r.priority(), r.enabled()));
        }
        if (result.size() > MAX_STAGES) throw new IllegalArgumentException("阶段数量超限，请使用高级规则编辑器");
        return List.copyOf(result);
    }

    private static String text(Map<String, RulePropertyValue> p, String key) {
        return p.get(key) instanceof RulePropertyValue.Text t ? t.value() : "";
    }
    private static Boolean flag(Map<String, RulePropertyValue> p, String key) {
        return p.get(key) instanceof RulePropertyValue.Flag f ? f.value() : null;
    }
    private static Double number(Map<String, RulePropertyValue> p, String key) {
        return p.get(key) instanceof RulePropertyValue.Numeric n ? n.value() : null;
    }
}

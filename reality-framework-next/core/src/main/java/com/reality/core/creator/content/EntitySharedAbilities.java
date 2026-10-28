package com.reality.core.creator.content;

import java.util.Set;

/** Physical abilities belong to one real mob, not to each observer's appearance. */
public record EntitySharedAbilities(Attributes attributes, Ai ai) {
    public record Attributes(double movementMultiplier, double armorBonus, double toughnessBonus,
                             double knockbackResistanceBonus, double followRangeBonus) {
        public Attributes {
            finite(movementMultiplier, "移动速度倍率");
            finite(armorBonus, "护甲加值");
            finite(toughnessBonus, "护甲韧性加值");
            finite(knockbackResistanceBonus, "击退抗性加值");
            finite(followRangeBonus, "原生追踪范围加值");
            if (movementMultiplier < 0 || movementMultiplier > 16)
                throw new IllegalArgumentException("生物移动倍率需要在 0～16 之间");
            if (knockbackResistanceBonus < -1 || knockbackResistanceBonus > 1)
                throw new IllegalArgumentException("生物击退抗性加值需要在 -1～1 之间");
        }
        public static Attributes defaults() { return new Attributes(1, 0, 0, 0, 0); }
    }

    /** These intervals control our pursuit goal, never rewrite a native mob's attack cooldown. */
    public record Ai(String mode, double range, double stopDistance, double speedMultiplier,
                     int attackIntervalTicks) {
        public Ai {
            if (mode == null || !Set.of("native", "stationary", "follow", "flee").contains(mode))
                throw new IllegalArgumentException("未知生物 AI 模式");
            finite(range, "AI 搜索范围");
            finite(stopDistance, "跟随停止距离");
            finite(speedMultiplier, "AI 寻路速度倍率");
            if (range <= 0 || range > 256) throw new IllegalArgumentException("AI 搜索范围需要大于 0 且不超过 256 格");
            if (stopDistance < 0 || stopDistance > range) throw new IllegalArgumentException("跟随停止距离需要在 0～搜索范围之间");
            if (speedMultiplier <= 0 || speedMultiplier > 16) throw new IllegalArgumentException("AI 寻路速度倍率需要大于 0 且不超过 16");
            if (attackIntervalTicks < 1 || attackIntervalTicks > 72000) throw new IllegalArgumentException("主动追击攻击间隔需要在 1～72000 tick 之间");
        }
        public boolean controlsMovement() { return !mode.equals("native"); }
        public static Ai defaults() { return new Ai("native", 32, 2, 1, 20); }
    }

    public boolean empty() { return attributes == null && ai == null; }
    private static void finite(double value, String label) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException(label + "需要有限数值");
    }
}

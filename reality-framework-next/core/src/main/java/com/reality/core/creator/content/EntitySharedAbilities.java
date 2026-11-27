package com.reality.core.creator.content;

import java.util.List;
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

    /** Block offsets from the mob's own post. Keeping the route relative lets a template be reused. */
    public record Waypoint(int x,int y,int z){
        public Waypoint{
            if(Math.abs((long)x)>4096||Math.abs((long)y)>4096||Math.abs((long)z)>4096)
                throw new IllegalArgumentException("巡逻点距驻点每轴最多 4096 格");
        }
    }

    /** These intervals control our pursuit goal, never rewrite a native mob's attack cooldown. */
    public record Ai(String mode, double range, double stopDistance, double speedMultiplier,
                     int attackIntervalTicks, List<Waypoint> route, String targetPolicy,String targetPlayer) {
        public Ai(String mode,double range,double stopDistance,double speedMultiplier,int attackIntervalTicks){
            this(mode,range,stopDistance,speedMultiplier,attackIntervalTicks,null,null,null);
        }
        public Ai {
            route=route==null||route.isEmpty()?null:List.copyOf(route);
            if(route!=null&&route.size()>64||"patrol".equals(mode)&&(route==null||route.size()<2))
                throw new IllegalArgumentException("巡逻需要 2～64 个路点");
            if("nearest".equals(targetPolicy))targetPolicy=null;
            if(targetPolicy!=null&&!Set.of("attacker","lowest_health","player").contains(targetPolicy))
                throw new IllegalArgumentException("未知的攻击目标选择");
            targetPlayer="player".equals(targetPolicy)?com.reality.core.creator.player.PlayerIdentity.normalize(targetPlayer):null;
            if("player".equals(targetPolicy)&&targetPlayer.isEmpty())throw new IllegalArgumentException("请填写目标玩家的游戏名或 UUID");
            if (mode == null || !Set.of("native", "stationary", "follow", "flee", "guard", "patrol").contains(mode))
                throw new IllegalArgumentException("未知生物 AI 模式");
            finite(range, "AI 搜索范围");
            finite(stopDistance, "跟随停止距离");
            finite(speedMultiplier, "AI 寻路速度倍率");
            if (range <= 0 || range > 256) throw new IllegalArgumentException("AI 搜索范围需要大于 0 且不超过 256 格");
            if (stopDistance < 0 || stopDistance > range) throw new IllegalArgumentException("跟随停止距离需要在 0～搜索范围之间");
            if (speedMultiplier <= 0 || speedMultiplier > 16) throw new IllegalArgumentException("AI 寻路速度倍率需要大于 0 且不超过 16");
            if (attackIntervalTicks < 1 || attackIntervalTicks > 72000) throw new IllegalArgumentException("主动追击攻击间隔需要在 1～72000 tick 之间");
        }
        public boolean controlsMovement() { return mode.equals("stationary")||mode.equals("follow")||mode.equals("flee"); }
        public boolean followsRoute(){return mode.equals("guard")||mode.equals("patrol");}
        public static Ai defaults() { return new Ai("native", 32, 2, 1, 20); }
    }

    public boolean empty() { return attributes == null && ai == null; }
    private static void finite(double value, String label) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException(label + "需要有限数值");
    }
}

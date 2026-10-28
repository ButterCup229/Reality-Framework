package com.reality.core.creator.graph;

import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Whitelist: a UI label is not a promise that every native field has an adapter. */
public final class StudioPropertyCatalog {
    public record Property(VariableDomain source,String key,String label,String unit) {}
    private StudioPropertyCatalog() {}
    public static final List<Property> READABLE=List.of(
            new Property(VariableDomain.PLAYER,"health","当前生命","生命点"),
            new Property(VariableDomain.PLAYER,"max_health","最大生命","生命点"),
            new Property(VariableDomain.PLAYER,"food","饥饿值","点"),
            new Property(VariableDomain.PLAYER,"saturation","饱和度","点"),
            new Property(VariableDomain.PLAYER,"experience_level","经验等级","级"),
            new Property(VariableDomain.PLAYER,"sneaking","正在潜行","0 / 1"),
            new Property(VariableDomain.PLAYER,"sprinting","正在疾跑","0 / 1"),
            new Property(VariableDomain.WORLD,"day_time","一天内时间","tick"),
            new Property(VariableDomain.WORLD,"game_time","存档运行时间","tick"),
            new Property(VariableDomain.WORLD,"raining","正在下雨","0 / 1"),
            new Property(VariableDomain.WORLD,"thundering","正在雷暴","0 / 1"),
            new Property(VariableDomain.ITEM,"count","实际数量","件"),
            new Property(VariableDomain.ITEM,"damage","已损耗耐久","点"),
            new Property(VariableDomain.ITEM,"max_damage","最大耐久","点"));
    public static Optional<Property> find(VariableDomain source,String key){return READABLE.stream().filter(p->p.source==source&&p.key.equals(key)).findFirst();}
}

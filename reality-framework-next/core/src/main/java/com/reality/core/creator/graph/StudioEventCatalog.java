package com.reality.core.creator.graph;

import com.reality.core.event.EventType;
import java.util.*;

/** Only events with a concrete adapter are offered by the new workbench. */
public final class StudioEventCatalog {
    public record Entry(EventType type,String label,boolean item,String hook,String semantics){}
    private StudioEventCatalog(){}
    public static final List<Entry> ENTRIES=List.of(
        new Entry(EventType.ON_USE_COMPLETE,"完成物品使用",true,"LivingEntityUseItemEvent.Finish","实际完成一次；中断不触发"),
        new Entry(EventType.ON_EAT_COMPLETE,"吃完食物",true,"LivingEntityUseItemEvent.Finish / EAT","完成食用后；与通用使用事件分别配置"),
        new Entry(EventType.ON_DRINK_COMPLETE,"喝完物品",true,"LivingEntityUseItemEvent.Finish / DRINK","完成饮用后；新创作物品目前只有食用能力"),
        new Entry(EventType.INTERVAL,"周期更新（tick）",true,"PlayerTickEvent.Post / EntityTickEvent.Post","每个符合位置的物品栈每隔 N tick 一次，不按栈内数量倍增"),
        new Entry(EventType.ON_DAMAGE,"玩家造成伤害后",false,"LivingDamageEvent.Post","实际伤害大于 0 后"),
        new Entry(EventType.ON_DAMAGED,"玩家受到伤害后",false,"LivingDamageEvent.Post","实际伤害大于 0 后，玩家指受伤者"),
        new Entry(EventType.ON_KILL_ENTITY,"玩家击杀生物",false,"LivingDeathEvent / LOWEST","未被取消的死亡事件"),
        new Entry(EventType.PLAYER_JOIN,"玩家加入世界",false,"PlayerLoggedInEvent","每次登录一次"),
        new Entry(EventType.PLAYER_LEAVE,"玩家离开世界",false,"PlayerLoggedOutEvent","退出时一次；只执行服务端数值效果")
    );
    public static Set<EventType> types(boolean itemsOnly){var set=EnumSet.noneOf(EventType.class);for(var e:ENTRIES)if(!itemsOnly||e.item)set.add(e.type);return Collections.unmodifiableSet(set);}
    public static Entry get(EventType type){return ENTRIES.stream().filter(e->e.type==type).findFirst().orElseThrow();}
}

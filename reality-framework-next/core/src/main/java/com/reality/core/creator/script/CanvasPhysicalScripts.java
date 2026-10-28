package com.reality.core.creator.script;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.event.EventType;
import java.util.*;

/** Explicit publication boundary while physical adapters are connected incrementally. */
public final class CanvasPhysicalScripts {
    public static boolean scripted(CanvasEventProgram program){return program.nodes().stream().anyMatch(n->n.script()!=null);}
    public static boolean scripted(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(e->scripted(e.program()));}
    public static boolean scripted(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(e->scripted(e.program()));}
    public static boolean placed(ItemBlueprint item){return item!=null&&item.placements().values().stream().anyMatch(CanvasPhysicalScripts::scripted);}
    public static void item(CanvasEventProgram program){
        if(!scripted(program))return;
        var events=program.combination()==null?List.of(program.event()):program.combination().events();
        if(!Set.of(EventType.ON_USE_AIR,EventType.ON_SNEAK_USE,EventType.ON_ATTACK_AIR,EventType.ON_SNEAK_ATTACK_AIR,EventType.ON_KEY_PRESS,EventType.ON_KEY_RELEASE,EventType.ON_JUMP,EventType.ON_SNEAK_START,EventType.ON_SNEAK_END,EventType.ON_SPRINT_START,EventType.ON_SPRINT_END,EventType.ON_USE_COMPLETE,EventType.ON_EAT_COMPLETE,EventType.ON_DAMAGE,EventType.ON_DAMAGED,EventType.ON_INTERACT,
                EventType.ON_EQUIP,EventType.ON_UNEQUIP,EventType.ON_EQUIPMENT_TICK,EventType.ON_BLOCK,EventType.ON_PICKUP,EventType.ON_DROP,EventType.ON_PLACE_COMPLETE,EventType.ON_BREAK_COMPLETE,EventType.ON_POTION_DRINK,EventType.ON_POTION_HIT,EventType.ON_POTION_PULSE,
                EventType.INTERVAL,EventType.VARIABLE_CHANGED,EventType.ON_ENTER_RANGE,EventType.ON_LEAVE_RANGE,EventType.CONDITION_SUSTAINED).containsAll(events))
            throw new IllegalArgumentException("此物品代码入口仍未接通，未发布");
        for(var node:program.nodes())if(node.script()!=null){
            if(!Set.of("actor","target","world","self").containsAll(node.script().permissions().keySet()))throw new IllegalArgumentException("物品代码不借用观看者；目标只来自本次真实命中或生物互动");
            if(node.script().permissions().containsKey("target")&&!program.potionInputs()&&!Set.of(EventType.ON_DAMAGE,EventType.ON_DAMAGED,EventType.ON_INTERACT).containsAll(events))throw new IllegalArgumentException("目标代码只用于即时攻击／受伤／生物互动及实际药剂命中后的流程；不存在的目标不会借用附近玩家");
        }
    }
    public static void unsupported(CanvasEventProgram program,String kind){
        if(scripted(program))throw new IllegalArgumentException(kind+"代码仍在接入，未发布或应用普通效果");
    }
    /** Check rights even for status-only scripts which have no variable references. */
    public static void object(CanvasEventProgram program,boolean actor,boolean target,boolean living){
        for(var node:program.nodes())if(node.script()!=null)for(var entry:node.script().permissions().entrySet()){
            String role=entry.getKey();
            if(!Set.of("actor","target","world","self").contains(role)||role.equals("actor")&&!actor||role.equals("target")&&!target)
                throw new IllegalArgumentException("对象代码引用了此入口没有的实际角色："+role);
            if(!entry.getValue().nativeStatuses().isEmpty()&&(role.equals("world")||role.equals("self")&&!living))
                throw new IllegalArgumentException("原版药水状态只能给实际生物或玩家；方块与世界可使用临时数值状态");
        }
    }
    public static void ground(CanvasEventProgram program){
        item(program);
        for(var node:program.nodes())if(node.script()!=null&&!Set.of("world","self").containsAll(node.script().permissions().keySet()))
            throw new IllegalArgumentException("地面代码没有实际持有人，只能声明世界与本物品权限，不借原丢出者、附近玩家或观看者");
    }
    private CanvasPhysicalScripts(){}
}

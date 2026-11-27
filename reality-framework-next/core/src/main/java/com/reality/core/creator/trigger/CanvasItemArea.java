package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Explicit nearby-player input for a physical item, including a stored item.
 * Radius is measured from its current carrier/container. Visibility is an additional gate. */
public record CanvasItemArea(double radius,String scope,String building,String card) {
    public CanvasItemArea {
        if(!Double.isFinite(radius)||radius<=0)throw new IllegalArgumentException("物品影响半径 X 必须大于 0");
        if(!Set.of("global","view","building").contains(scope))throw new IllegalArgumentException("物品影响范围类型无效");
        building=building==null?"":building;card=card==null?"":card;
        if(scope.equals("building")){
            UUID.fromString(building);
            if(!card.isEmpty()&&!card.equals("base"))UUID.fromString(card);
        }else if(!building.isEmpty()||!card.isEmpty())throw new IllegalArgumentException("建筑关联仅用于建筑卡范围");
    }
    public void validate(CanvasEventProgram program){
        if(program.id()==null||program.event()!=EventType.INTERVAL||program.schedule()==null
                ||!program.schedule().timerMode().equals("interval")||program.schedule().delay()!=0||program.schedule().repeat()!=0
                ||program.delay()!=null||program.combination()!=null||program.sequence()!=null||program.functionSource()!=null)
            throw new IllegalArgumentException("物品周围效果使用独立周期触发，可在前面连接数值检查");
        for(var ref:program.references()){
            if(ref.kind()==StudioDataInput.Kind.TIMER||!Set.of(VariableDomain.ITEM,VariableDomain.WORLD,VariableDomain.PLAYER).contains(ref.source())
                    ||ref.source()==VariableDomain.PLAYER&&ref.role()!=StudioDataInput.Role.TARGET)
                throw new IllegalArgumentException("物品周围检查使用本物品、世界或范围目标玩家");
        }
        for(var node:program.nodes()){
            if(node.script()!=null)throw new IllegalArgumentException("物品周围效果请使用已接入的效果子卡");
            if(node.region()!=null)validateRegion(node.region());
            var effect=node.effect();
            if(effect!=null&&(effect.target()!=VariableDomain.PLAYER||effect.role()!=StudioDataInput.Role.TARGET
                    ||effect.recipients()!=null&&!effect.recipients().mode().equals("event")))
                throw new IllegalArgumentException("物品周围效果作用于范围目标玩家，可设置玩家黑名单");
        }
        for(var source:program.eventSources())if(source.range()!=null)validateRegion(source.range().region());
    }
    private static void validateRegion(CanvasRegion region){
        if(!Set.of("self","target").contains(region.subject())||region.shape().equals("sphere")&&!Set.of("self","target","fixed").contains(region.origin()))
            throw new IllegalArgumentException("物品周围范围使用本物品或范围目标的位置");
    }
    public long period(CanvasEventProgram program){
        return Math.multiplyExact(program.schedule().interval(),switch(program.schedule().timeUnit()){case "second"->20L;case "day"->24000L;default->1L;});
    }
}

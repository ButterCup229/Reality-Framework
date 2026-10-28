package com.reality.common.creator.schema;

import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.reality.core.event.EventType;
import java.util.Set;

/** Reject new authored capabilities in catalogs claiming an older contract. */
public final class EditorContentSchema {
    private static final Set<EventType> CLICKS=Set.of(EventType.ON_SNEAK_USE,EventType.ON_ATTACK_AIR,EventType.ON_SNEAK_ATTACK_AIR);
    private EditorContentSchema(){}
    private static boolean capabilities(ItemBlueprint.Capabilities c){
        return c.book()!=null||c.visuals()!=null||c.actions().stream().anyMatch(Set.of("sneak_use","attack_air","sneak_attack_air")::contains);
    }
    private static boolean canvas(CanvasItemProgram graph){
        return graph!=null&&graph.nodes().stream().anyMatch(n->n.text()!=null||capabilities(n.capabilities()));
    }
    public static boolean has(ItemBlueprint item){
        return capabilities(item.capabilities())||canvas(item.canvas())||canvas(item.ground())
                ||item.events().stream().anyMatch(p->CLICKS.stream().anyMatch(p::accepts));
    }
    public static boolean has(EntityBlueprint entity){return canvas(entity.canvas());}
    public static boolean clicks(ExternalRule rule){return rule.eventPrograms().stream().anyMatch(p->CLICKS.stream().anyMatch(p::accepts));}
}

package com.reality.common.creator.schema;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerObjects;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasEventProgram;

import java.util.Set;

/** Version gates based on typed executable capabilities, never on arbitrary JSON field names. */
public final class GameplayPresentationSchema {
    private GameplayPresentationSchema(){}
    public static boolean media(CanvasMediaAction media){
        return media!=null&&(!media.group().isEmpty()||!media.repeat().equals("restart")||media.fadeIn()!=0||media.fadeOut()!=0||Set.of("pause","resume").contains(media.mode()));
    }
    public static boolean effect(CanvasEventProgram.Effect effect){
        return effect!=null&&(media(effect.mediaAction())||effect.status()!=null&&effect.status().presentation()!=null
                ||effect.nativeStatus()!=null&&effect.nativeStatus().presentation()!=null
                ||effect.behaviorAction()!=null&&effect.behaviorAction().presentation()!=null);
    }
    public static boolean program(CanvasEventProgram program){return program!=null&&program.nodes().stream().anyMatch(node->effect(node.effect()));}
    public static boolean has(CanvasEventProgram program){return program(program);}
    public static boolean has(CanvasPlayerBehavior behavior){return behavior!=null&&behavior.nodes().stream().anyMatch(node->node.presentation()!=null);}
    public static boolean has(CanvasPlayerObjects objects){return objects!=null&&objects.expandedAttributes();}
    public static boolean has(ItemBlueprint item){return item!=null&&(item.events().stream().anyMatch(GameplayPresentationSchema::program)||item.placements().values().stream().anyMatch(GameplayPresentationSchema::has));}
    public static boolean has(BlockBlueprint block){return block!=null&&block.events().stream().anyMatch(event->program(event.program()));}
    public static boolean has(EntityBlueprint entity){return entity!=null&&entity.events().stream().anyMatch(event->program(event.program()));}
    public static boolean has(ExternalRule rule){return rule!=null&&(has(rule.playerObjects())||has(rule.program())||rule.eventPrograms().stream().anyMatch(GameplayPresentationSchema::program));}
}

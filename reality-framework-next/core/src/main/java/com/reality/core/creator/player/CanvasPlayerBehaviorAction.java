package com.reality.core.creator.player;

import com.reality.core.creator.effect.CanvasStatusPresentation;

import java.util.*;

/** An event grants a bounded permission lease; it does not freeze the checking graph. */
public record CanvasPlayerBehaviorAction(UUID rule, String card, CanvasPlayerBehavior.Action action,
                                         boolean allowed, CanvasBehaviorTargets targets, long duration,CanvasStatusPresentation presentation) {
    public CanvasPlayerBehaviorAction(UUID rule,String card,CanvasPlayerBehavior.Action action,boolean allowed,CanvasBehaviorTargets targets,long duration){this(rule,card,action,allowed,targets,duration,null);}
    public CanvasPlayerBehaviorAction {
        Objects.requireNonNull(rule);Objects.requireNonNull(action);
        targets=targets==null?CanvasBehaviorTargets.NONE:targets;
        if(card==null||card.isBlank()||card.length()>256||duration<1||duration>9_007_199_254_740_991L)
            throw new IllegalArgumentException("定时行为需要卡片身份与正整数持续 tick");
        // Keep target-list validation identical to conditional behavior.
        new CanvasPlayerBehavior.Node(List.of(),true,Integer.MIN_VALUE,null,action,allowed,List.of(),card,targets);
    }
    public CanvasPlayerBehavior.Output output(int priority) {
        return new CanvasPlayerBehavior.Output(new CanvasPlayerBehavior.Node(List.of(),true,Integer.MIN_VALUE,
                null,action,allowed,List.of(),card,targets,presentation),priority);
    }
}

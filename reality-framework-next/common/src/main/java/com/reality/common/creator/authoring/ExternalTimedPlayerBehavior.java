package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import com.reality.common.creator.schema.ExternalStatusPresentation;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerBehaviorAction;
import com.reality.core.variable.VariableDefinition;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Pure authoring parser. The source identity is assigned by the owning compiler, never the draft. */
final class ExternalTimedPlayerBehavior {
    static CanvasPlayerBehaviorAction read(UUID source, JsonObject node,
            Map<String,VariableDefinition> definitions, Set<VariableDefinition> used) {
        if(!text(node,"behaviorMode","condition").equals("timed"))
            throw new IllegalArgumentException("物品事件的玩家行为请选择“触发后计时”；随条件控制用于玩家规则");
        if(!Set.of("allow","deny").contains(text(node,"behaviorDecision","")))
            throw new IllegalArgumentException("玩家行为需要选择允许或禁止");
        // enabled is an obsolete effect field, not the behavior permission or a subcard switch.
        return new CanvasPlayerBehaviorAction(source,text(node,"id",""),
            CanvasPlayerBehavior.Action.parse(text(node,"behaviorAction","")),
            text(node,"behaviorDecision","").equals("allow"),
            ExternalPlayerBehaviorCompiler.targets(node,definitions,used),
            ExternalFunctions.integer(node,"behaviorTicks",200),ExternalStatusPresentation.read(node));
    }
    private ExternalTimedPlayerBehavior() {}
}

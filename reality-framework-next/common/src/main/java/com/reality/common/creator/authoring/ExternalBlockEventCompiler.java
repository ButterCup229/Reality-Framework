package com.reality.common.creator.authoring;

import com.reality.core.creator.trigger.CanvasBlockEvent;
import com.google.gson.*;
import com.reality.core.event.EventType;
import com.reality.core.variable.*;
import java.util.*;
/** Block-specific audience policy, over the shared object-event graph compiler. */
final class ExternalBlockEventCompiler {
    record Result(List<CanvasBlockEvent> events,Set<VariableDefinition> definitions) {}
    static Result extract(JsonObject studio,JsonObject board,Set<String> blockRefs){
        var compiled=ExternalObjectEventCompiler.extract(studio,board,blockRefs,VariableDomain.BLOCK);
        var events=new ArrayList<CanvasBlockEvent>();
        for(var e:compiled.events()){
            CanvasBlockEvent.Players players;
            if(e.source().has("players")){
                var raw=e.source().getAsJsonObject("players");
                if(!Set.of("mode","region").containsAll(raw.keySet()))throw new IllegalArgumentException("未知方块玩家选择参数");
                players=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,CanvasBlockEvent.Players.class);
            }else players=new CanvasBlockEvent.Players(!e.program().periodicCombination()&&Set.of(EventType.ON_INTERACT,EventType.ON_BREAK_COMPLETE).contains(e.program().event())?"user":"none",null);
            var budget=ExternalTimeBudgetCompiler.read(e.source());events.add(new CanvasBlockEvent(e.program(),players,budget!=null&&budget.enabled()?budget:null));
        }
        return new Result(List.copyOf(events),compiled.definitions());
    }
    private ExternalBlockEventCompiler(){}
}

package com.reality.common.creator.authoring;

import com.google.gson.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.text;

/** Empty event/effect parents remain editable drafts, never executable gates or outputs. */
final class ExternalEmptyTriggerDrafts {
    private ExternalEmptyTriggerDrafts() {}

    static void prune(JsonObject board) {
        var nodes=board.getAsJsonArray("nodes");var edges=board.getAsJsonArray("edges");
        var empty=new HashSet<String>();
        for(var raw:nodes){var n=raw.getAsJsonObject();
            boolean emptyTrigger=text(n,"type","").equals("trigger")&&n.has("event")
                    &&n.get("event").isJsonPrimitive()&&n.getAsJsonPrimitive("event").isString()
                    &&n.get("event").getAsString().isEmpty()&&!n.has("events");
            boolean emptyEffect=text(n,"type","").equals("effect")&&n.has("emptyEffect")
                    &&n.get("emptyEffect").isJsonPrimitive()&&n.getAsJsonPrimitive("emptyEffect").isBoolean()
                    &&n.get("emptyEffect").getAsBoolean();
            boolean emptyRandom=text(n,"type","").equals("random")&&n.has("results")&&n.get("results").isJsonArray()&&n.getAsJsonArray("results").isEmpty();
            if(emptyTrigger||emptyEffect||emptyRandom)empty.add(text(n,"id",""));
        }
        if(empty.isEmpty())return;
        var outputs=new HashMap<String,List<String>>();var incoming=new HashSet<String>();
        for(var raw:edges){var e=raw.getAsJsonObject();String from=text(e,"from",""),to=text(e,"to","");
            outputs.computeIfAbsent(from,k->new ArrayList<>()).add(to);incoming.add(to);
        }
        var roots=new ArrayList<String>();for(var raw:nodes){String id=text(raw.getAsJsonObject(),"id","");if(!incoming.contains(id))roots.add(id);}
        var removed=reachable(empty,outputs,Set.of());removed.removeAll(reachable(roots,outputs,empty));
        // Guards used solely by an empty branch are inert too. Other orphaned
        // authored nodes remain, so normal compiler validation still reports them.
        for(boolean changed=true;changed;){changed=false;for(var raw:nodes){var n=raw.getAsJsonObject();String id=text(n,"id","");var next=outputs.getOrDefault(id,List.of());
            if(Set.of("check","range","trigger").contains(text(n,"type",""))&&!removed.contains(id)
                    &&!next.isEmpty()&&removed.containsAll(next)){removed.add(id);changed=true;}
        }}
        nodes.asList().removeIf(n->removed.contains(text(n.getAsJsonObject(),"id","")));
        edges.asList().removeIf(e->removed.contains(text(e.getAsJsonObject(),"from",""))||removed.contains(text(e.getAsJsonObject(),"to","")));
    }

    private static Set<String> reachable(Collection<String> starts,Map<String,List<String>> outputs,Set<String> stop){
        var seen=new HashSet<String>();var pending=new ArrayDeque<>(starts);
        while(!pending.isEmpty()){String id=pending.remove();if(stop.contains(id)||!seen.add(id))continue;pending.addAll(outputs.getOrDefault(id,List.of()));}
        return seen;
    }
}

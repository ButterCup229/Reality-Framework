package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.core.creator.player.PlayerIdentity;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.text;

/** Compile-only identity guard, ANDed with the check even when its value rows use ANY. */
final class ExternalCheckIdentity {
    static JsonObject materialize(JsonObject state){var copy=state.deepCopy();for(var b:copy.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards"))board(b.getAsJsonObject());return copy;}
    static void board(JsonObject board){
        if(!board.has("nodes")||!board.has("edges"))return;var nodes=board.getAsJsonArray("nodes");var edges=board.getAsJsonArray("edges");
        var ids=new HashSet<String>();for(var n:nodes)ids.add(text(n.getAsJsonObject(),"id",""));
        for(var raw:List.copyOf(nodes.asList())){var n=raw.getAsJsonObject();if(!text(n,"type","").equals("check"))continue;String identity=PlayerIdentity.normalize(text(n,"playerId","").trim());if(identity.isEmpty())continue;
            String role=text(n,"playerIdSource","actor");if(!Set.of("actor","target","observer").contains(role))throw new IllegalArgumentException("检查卡 ID 锁定需要选择玩家角色");
            String id=text(n,"id",""),guard=id+"_identity";while(ids.contains(guard))guard+="_";ids.add(guard);
            var gate=new JsonObject();gate.addProperty("id",guard);gate.addProperty("type","check");gate.addProperty("name",text(n,"name","检查卡")+" · 玩家 ID");gate.addProperty("mode","all");gate.add("priority",n.get("priority"));
            var c=new JsonObject();c.addProperty("source",role);c.addProperty("ref",PlayerIdentity.INPUT_PREFIX+identity);c.addProperty("op","==");c.addProperty("right","number");c.addProperty("value",1);var conditions=new JsonArray();conditions.add(c);gate.add("conditions",conditions);nodes.add(gate);
            for(var edge:List.copyOf(edges.asList())){var e=edge.getAsJsonObject();if(text(e,"to","").equals(id))e.addProperty("to",guard);
                if(text(e,"from","").equals(id)&&text(e,"port","").equals("no")){var no=e.deepCopy();no.addProperty("id",guard+"_no_"+edges.size());no.addProperty("from",guard);edges.add(no);}}
            var yes=new JsonObject();yes.addProperty("id",guard+"_yes");yes.addProperty("from",guard);yes.addProperty("to",id);yes.addProperty("port","yes");edges.add(yes);n.remove("playerId");n.remove("playerIdSource");
        }
    }
    private ExternalCheckIdentity(){}
}

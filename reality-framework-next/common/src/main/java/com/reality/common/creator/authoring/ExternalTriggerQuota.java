package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.core.creator.trigger.CanvasTriggerQuota;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Author-only subcards lower to private guards and ordinary transactional outputs. */
final class ExternalTriggerQuota {
    static void board(JsonObject board){
        var nodes=board.getAsJsonArray("nodes");var edges=board.getAsJsonArray("edges");var quotas=new HashMap<String,CanvasTriggerQuota>();var ids=new HashSet<String>();
        for(var raw:nodes)ids.add(text(raw.getAsJsonObject(),"id",""));
        for(var raw:nodes){var n=raw.getAsJsonObject();if(!text(n,"type","").equals("trigger")||!n.has("mounts"))continue;var m=n.getAsJsonObject("mounts");
            if(!m.has("once"))continue;var q=m.getAsJsonObject("once");
            fields(q,Set.of("enabled","scope","minimum","capacity","initial","reset"));
            if(flag(q,"enabled",true)){
                String id=text(n,"id","");var quota=new CanvasTriggerQuota(UUID.nameUUIDFromBytes(("reality:quota:"+text(board,"id","")+":"+id).getBytes(StandardCharsets.UTF_8)),text(q,"scope","player"),integer(q,"minimum",0),integer(q,"capacity",1),integer(q,"initial",1),text(q,"reset","keep"));
                quotas.put(id,quota);n.addProperty("quota",quota.key());
            }m.remove("once");
        }
        var added=new ArrayList<JsonObject>();
        for(var raw:nodes){var n=raw.getAsJsonObject();if(!text(n,"type","").equals("trigger")||!n.has("mounts"))continue;var m=n.getAsJsonObject("mounts");
            if(!m.has("restore"))continue;var r=m.getAsJsonObject("restore");m.remove("restore");
            fields(r,Set.of("enabled","trigger","amount","full"));
            String target=text(r,"trigger","");if(!flag(r,"enabled",true)||target.isEmpty())continue;
            var q=quotas.get(target);if(q==null)throw new IllegalArgumentException("恢复次数必须选择本画板中已启用次数限制的触发卡");
            int amount=integer(r,"amount",1);if(amount<1)throw new IllegalArgumentException("恢复次数必须是正整数");
            String id=text(n,"id","")+":restore-quota";while(!ids.add(id))id+=":";var effect=new JsonObject();effect.addProperty("id",id);effect.addProperty("type","effect");effect.addProperty("effect",flag(r,"full",false)?"quota_reset":"quota_restore");effect.addProperty("quota",q.key());effect.addProperty("value",amount);added.add(effect);
            var edge=new JsonObject();edge.addProperty("id",id+":link");edge.addProperty("from",text(n,"id",""));edge.addProperty("to",id);edge.addProperty("port","next");edges.add(edge);
        }
        added.forEach(nodes::add);
    }
    private static int integer(JsonObject n,String key,int fallback){return n.has(key)?n.get(key).getAsBigDecimal().intValueExact():fallback;}
    private static void fields(JsonObject value,Set<String> keys){if(!keys.containsAll(value.keySet()))throw new IllegalArgumentException("未知触发次数参数");for(String key:List.of("enabled","full"))if(value.has(key)&&(!value.get(key).isJsonPrimitive()||!value.getAsJsonPrimitive(key).isBoolean()))throw new IllegalArgumentException("触发次数开关必须为布尔值");}
    private ExternalTriggerQuota(){}
}

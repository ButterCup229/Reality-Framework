package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.core.creator.content.ObjectText;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

final class ExternalObjectText {
    private ExternalObjectText(){}
    static ObjectText read(JsonObject board,String owner){
        ObjectText result=null;boolean found=false;
        for(var raw:board.getAsJsonArray("nodes")){
            var n=raw.getAsJsonObject();
            if(!text(n,"type","").equals("function")||!text(n,"ability","").equals("name")||!text(n,"parentId","").equals(owner))continue;
            if(found)throw new IllegalArgumentException("同一对象只能挂一张名称卡");found=true;
            var p=n.has("params")?n.getAsJsonObject("params"):new JsonObject();
            if(!java.util.Set.of("displayName","description").containsAll(p.keySet()))throw new IllegalArgumentException("名称卡包含未知参数");
            if(flag(n,"enabled",true))result=new ObjectText(text(p,"displayName",""),text(p,"description",""));
        }
        return result;
    }
}

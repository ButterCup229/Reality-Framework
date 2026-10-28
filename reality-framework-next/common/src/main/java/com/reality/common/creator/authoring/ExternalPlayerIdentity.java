package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import com.reality.core.creator.player.PlayerIdentity;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.text;

final class ExternalPlayerIdentity {
    static String read(JsonObject object) {
        if(object.has("playerId")&&(!object.get("playerId").isJsonPrimitive()||!object.getAsJsonPrimitive("playerId").isString()))
            throw new IllegalArgumentException("玩家 ID 必须是用户名或 UUID 文本");
        String value=PlayerIdentity.normalize(text(object,"playerId",""));
        if(!value.isEmpty()&&!text(object,"kind","").equals("player"))
            throw new IllegalArgumentException("只有玩家对象卡可以锁定玩家 ID");
        return value;
    }
    private ExternalPlayerIdentity() {}
}

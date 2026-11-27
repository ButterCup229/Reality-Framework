package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import com.reality.common.creator.schema.CreatorJson;
import com.reality.core.creator.media.*;
import java.util.Set;
import static com.reality.common.creator.graph.DraftFields.text;

/** Compiles data-only audio settings; absent settings retain old media identity. */
final class ExternalAudioEffects {
    static AudioEffectSettings settings(JsonObject n) {
        boolean present = Set.of("mediaEffects","mediaEffectGain","mediaPitch").stream().anyMatch(k -> n.has(k) && !n.get(k).isJsonNull());
        if (!present) return null;
        var chain = CreatorJson.JSON.fromJson(n.get("mediaEffects"),AudioEffectChain.class);
        return new AudioEffectSettings(number(n,"mediaEffectGain",1),number(n,"mediaPitch",0),chain==null?AudioEffectChain.EMPTY:chain);
    }
    static CanvasMediaAction game(JsonObject n) {
        String mode=text(n,"voiceMode","condition");
        if(!Set.of("condition","timed").contains(mode))throw new IllegalArgumentException("游戏声音控制持续方式无效");
        var settings=settings(n);
        var effect=new CanvasGameSoundEffect(mode.equals("condition"),0,settings==null?AudioEffectSettings.DEFAULT:settings,categories(n),text(n,"audioVoiceDirection","both"));
        return new CanvasMediaAction("game_sound","","",text(n,"mediaMode","replace"),text(n,"mediaChannel","game-sound"),
                0,false,0,0,100,100,1,"cover",effect.sustained()?1.5:number(n,"voiceDuration",10),null,null,"","restart",0,0,null,effect);
    }
    private static java.util.List<String> categories(JsonObject n){
        if(!n.has("audioCategories"))return CanvasGameSoundEffect.DEFAULT_CATEGORIES;
        if(!n.get("audioCategories").isJsonArray())throw new IllegalArgumentException("声音类别须为列表");
        var result=new java.util.ArrayList<String>();
        for(var value:n.getAsJsonArray("audioCategories")){
            if(!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isString())throw new IllegalArgumentException("声音类别须为文本");
            result.add(value.getAsString());
        }
        return result;
    }
    private static double number(JsonObject n,String key,double fallback){
        if(!n.has(key)||n.get(key).isJsonNull())return fallback;
        if(!n.get(key).isJsonPrimitive()||!n.getAsJsonPrimitive(key).isNumber())throw new IllegalArgumentException("音效参数须为数值");
        return n.get(key).getAsDouble();
    }
    private ExternalAudioEffects(){}
}

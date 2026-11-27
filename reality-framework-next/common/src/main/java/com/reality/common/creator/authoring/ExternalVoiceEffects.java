package com.reality.common.creator.authoring;

import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.media.CanvasVoiceAction;

import com.google.gson.JsonObject;
import java.util.Set;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.text;

final class ExternalVoiceEffects {
    static CanvasMediaAction action(JsonObject n) {
        String mode = text(n, "voiceMode", "condition");
        if (!Set.of("condition", "timed").contains(mode)) throw new IllegalArgumentException("语音持续方式无效");
        var action = new CanvasVoiceAction(mode.equals("condition"), text(n,"voiceSend","keep"), text(n,"voiceReceive","keep"),
                number(n,"voiceDistance"), number(n,"voiceWhisperDistance"), number(n,"voiceInputGain"), number(n,"voiceOutputGain"),
                text(n,"voiceGroupMode","keep"), text(n,"voiceGroupName",""), text(n,"voiceGroupType","NORMAL"),
                n.has("voiceLockGroup") && n.get("voiceLockGroup").getAsBoolean(),players(n,"voiceSendTo"),players(n,"voiceReceiveFrom"),
                number(n,"voiceInputPitch"),number(n,"voiceOutputPitch"),
                effects(n,"voiceInputEffects"),effects(n,"voiceOutputEffects"));
        return new CanvasMediaAction("voice","","",text(n,"mediaMode","replace"),text(n,"mediaChannel","voice"),
                0,false,0,0,100,100,1,"cover",action.sustained()?1.5:n.has("voiceDuration")?n.get("voiceDuration").getAsDouble():10,null,action);
    }
    private static java.util.List<String> players(JsonObject n,String key){String input=text(n,key,"").trim();if(input.length()>1400)throw new IllegalArgumentException("语音名单过长");return input.isEmpty()?java.util.List.of():java.util.Arrays.stream(input.split("[\\s,，;；]+" )).toList();}
    private static Double number(JsonObject n,String key) { return n.has(key) && !n.get(key).isJsonNull() ? n.get(key).getAsDouble() : null; }
    private static com.reality.core.creator.media.AudioEffectChain effects(JsonObject n,String key) {
        return com.reality.common.creator.schema.CreatorJson.JSON.fromJson(n.get(key), com.reality.core.creator.media.AudioEffectChain.class);
    }
    private ExternalVoiceEffects() {}
}

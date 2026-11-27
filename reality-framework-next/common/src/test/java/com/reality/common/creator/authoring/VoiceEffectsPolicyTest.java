package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.common.creator.media.VoiceControlState;
import com.reality.core.creator.media.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class VoiceEffectsPolicyTest {
    static CanvasMediaAction action(String input,String output){var json=new JsonObject();if(input!=null)json.add("voiceInputEffects",JsonParser.parseString(input));if(output!=null)json.add("voiceOutputEffects",JsonParser.parseString(output));return ExternalVoiceEffects.action(json);}
    @Test void missingChainInheritsButExplicitEmptyChainOverridesAndExpiryRestores(){
        String echo="{\"version\":1,\"effects\":[{\"type\":\"echo\",\"parameters\":{}}]}";String empty="{\"version\":1,\"effects\":[]}";
        var state=new VoiceControlState();var a=UUID.randomUUID();var b=UUID.randomUUID();var low=action(echo,echo);var higher=action(null,empty);
        state.apply(a,"low",low,1,0);state.apply(a,"high",higher,2,0);state.apply(b,"other",action(empty,null),1,0);
        var before=state.snapshot(0);assertEquals(1,before.get(a).inputEffects().effects().size());assertTrue(before.get(a).outputEffects().effects().isEmpty());assertTrue(before.get(b).inputEffects().effects().isEmpty());
        state.stopSource("high");assertEquals(1,state.snapshot(1).get(a).outputEffects().effects().size());assertTrue(before.get(a).outputEffects().effects().isEmpty());
        assertTrue(state.snapshot(30).isEmpty());
    }
}

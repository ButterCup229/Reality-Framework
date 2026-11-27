package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.common.creator.media.GameSoundControlState;
import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.core.creator.trigger.CanvasRegion;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.reality.common.creator.authoring.ExternalDirectTriggerTest.*;

class GameSoundAreaTest {
    @Test void twoPointRangeGatesSustainedAudioAndLeavingLetsLeaseExpire(){
        var doc=ScreenEffectTest.document(false);var board=board(doc);var output=node(board,"out");
        output.addProperty("effect","game_sound");output.addProperty("mediaEffectGain",.5);output.addProperty("audioVoiceDirection","send");
        output.add("audioCategories",JsonParser.parseString("[\"music\",\"voice_chat\"]"));
        board.getAsJsonArray("nodes").add(JsonParser.parseString("""
          {"id":"area","type":"range","priority":5,"region":{"subject":"actor","shape":"box","origin":"fixed","dimension":"minecraft:overworld","minX":10,"minY":10,"minZ":10,"maxX":0,"maxY":0,"maxZ":0,"centerX":0,"centerY":0,"centerZ":0,"radius":0}}
          """));
        for(var edge:board.getAsJsonArray("edges"))if(edge.getAsJsonObject().get("to").getAsString().equals("out"))edge.getAsJsonObject().addProperty("to","area");
        edge(board,"area","out","yes");var original=doc.deepCopy();
        var program=ExternalPlayerRuleCompiler.compile(doc,"daily").rule().eventPrograms().getFirst();assertEquals(original,doc);
        class Context extends ExternalCanvasCompilerTest.Context {double x=5;public CanvasRegion.Position position(String subject){return new CanvasRegion.Position(x,5,5,"minecraft:overworld");}}
        var context=new Context();context.values.put("rule:score",10d);var runtime=new CanvasSustainedState(program);var state=new GameSoundControlState();
        var effect=runtime.sample(context,true,0).getFirst();assertTrue(effect.sustainedMedia());state.apply("rule",effect.mediaAction().gameSoundPriority(effect.priority()));
        assertEquals(.5,state.current("music").gain());assertEquals(.5,state.current("voice_chat_send").gain());assertTrue(state.current("voice_chat_receive").bypass());assertTrue(state.current("record").bypass());
        context.x=11;assertTrue(runtime.sample(context,true,1).isEmpty());state.advance(1.5);assertTrue(state.current("music").bypass());
        context.x=5;assertEquals(1,runtime.sample(context,true,2).size());
    }
}

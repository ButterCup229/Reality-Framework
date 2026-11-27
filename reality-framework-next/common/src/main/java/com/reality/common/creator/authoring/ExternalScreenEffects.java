package com.reality.common.creator.authoring;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.media.CanvasScreenEffect;

import com.google.gson.*;
import com.reality.core.variable.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Authoring-only continuous screen branches get a private sustained gate, never a saved UI card. */
final class ExternalScreenEffects {
    static void board(JsonObject board){
        var nodes=board.getAsJsonArray("nodes");var edges=board.getAsJsonArray("edges");var map=new HashMap<String,JsonObject>();nodes.forEach(raw->map.put(text(raw.getAsJsonObject(),"id",""),raw.getAsJsonObject()));
        for(var raw:List.copyOf(nodes.asList())){var n=raw.getAsJsonObject();if(!text(n,"type","").equals("effect")||!Set.of("screen","voice","game_sound").contains(text(n,"effect","")))continue;n.addProperty("_screenBoard",text(board,"id",""));boolean voice=Set.of("voice","game_sound").contains(text(n,"effect",""));if(text(n,voice?"voiceMode":"screenMode","condition").equals("timed")||voice&&text(n,"mediaMode","replace").equals("stop"))continue;
            String id=text(n,"id","");if(edges.asList().stream().noneMatch(e->text(e.getAsJsonObject(),"to","").equals(id)))continue;var seen=new HashSet<String>();var pending=new ArrayDeque<String>();pending.add(id);boolean gated=false;
            while(!pending.isEmpty()){String key=pending.remove();if(!seen.add(key))continue;var at=map.get(key);if(at==null)continue;
                if(text(at,"type","").equals("function"))throw new IllegalArgumentException("持续视听效果接动作功能后请使用触发后计时");
                if(text(at,"type","").equals("trigger")){if(!text(at,"event","").equals("sustain")||at.has("events"))throw new IllegalArgumentException("持续视听效果按条件维持时只接持续检查；动作之后显示一段时间请选触发后计时");gated=true;}
                for(var e:edges){var edge=e.getAsJsonObject();if(text(edge,"to","").equals(key))pending.add(text(edge,"from",""));}
            }
            if(gated)continue;String gate=id+(voice?"_voice_sustain":"_screen_sustain");while(map.containsKey(gate))gate+="_";
            var t=new JsonObject();t.addProperty("id",gate);t.addProperty("type","trigger");t.addProperty("name",voice?"语音控制持续检查":"屏幕效果持续检查");t.addProperty("event","sustain");nodes.add(t);map.put(gate,t);
            for(var e:edges){var edge=e.getAsJsonObject();if(text(edge,"to","").equals(id))edge.addProperty("to",gate);}
            var link=new JsonObject();link.addProperty("id",gate+"_out");link.addProperty("from",gate);link.addProperty("to",id);link.addProperty("port","next");edges.add(link);
        }
    }
    static CanvasMediaAction action(JsonObject n,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){
        String mode=text(n,"screenMode","condition"),kind=text(n,"screenType","vignette"),driver=text(n,"screenDriver","fixed");
        if(!Set.of("condition","timed").contains(mode)||!Set.of("fixed","value").contains(driver))throw new IllegalArgumentException("屏幕效果持续或强度方式无效");
        StudioDataInput input=driver.equals("value")?screenInput(n,definitions,used):null;
        boolean filter=kind.equals("filter");
        String color=filter?text(n,"screenFilterColor","#ffffff"):text(n,"screenColor","#000000");if(!color.matches("#[0-9a-fA-F]{6}"))throw new IllegalArgumentException("屏幕效果颜色无效");
        var screen=new CanvasScreenEffect(kind,mode.equals("condition"),number(n,"screenIntensity",.35),input,number(n,"screenInputFrom",0),number(n,"screenInputTo",100),number(n,"screenStrengthFrom",0),number(n,"screenStrengthTo",1),Integer.parseInt(color.substring(1),16),number(n,"screenEdge",20),text(n,"screenMotion","none"),number(n,"screenPeriod",4),number(n,"screenAmplitude",.2),number(n,"screenFadeIn",.4),number(n,"screenFadeOut",.8),filter?number(n,"screenSaturation",0):null);
        return new CanvasMediaAction(kind.equals("image")?"image":"screen",kind.equals("image")?text(n,"mediaResource",""):"",kind.equals("image")?text(n,"mediaHash",""):"","replace","screen-"+identity("screen:"+text(n,"_screenBoard","")+":"+text(n,"id","")),0,false,number(n,"mediaX",0),number(n,"mediaY",0),number(n,"mediaWidth",100),number(n,"mediaHeight",100),1,text(n,"mediaFit","cover"),screen.sustained()?1.5:number(n,"screenDuration",5),screen);
    }
    private static StudioDataInput screenInput(JsonObject n,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){
        String source=text(n,"screenSource","actor"),ref=text(n,"screenRef","");
        if(!Set.of("actor","target","world","self").contains(source))throw new IllegalArgumentException("屏幕效果只读取实际玩家、世界或本对象");
        if(source.equals("self")&&!ref.startsWith("timer:")){var d=definitions.get(ref);if(d==null||!Set.of(VariableDomain.ITEM,VariableDomain.BLOCK,VariableDomain.ENTITY).contains(d.domain()))throw new IllegalArgumentException("请选择本对象分区中的数值");used.add(d);return StudioDataInput.variable(d.domain(),d.id().toString());}
        if(!n.has("screenSource")){n=n.deepCopy();n.addProperty("screenSource","actor");}
        return input(n,"screenSource","screenRef",definitions,used);
    }
    private static double number(JsonObject n,String key,double fallback){return n.has(key)?n.get(key).getAsDouble():fallback;}
    private ExternalScreenEffects(){}
}

package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import com.reality.core.creator.media.CanvasMediaAction;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;

/** Editor aliases compile to the existing validated, content-addressed media transport. */
public final class ExternalMediaActions {
    /** Freeze authored host identity before object lowering renames individual graph nodes. */
    static void board(JsonObject board){
        for(var raw:board.getAsJsonArray("nodes")){
            var n=raw.getAsJsonObject();
            if(text(n,"type","").equals("effect")&&text(n,"mediaGroup","").equals("card"))n.addProperty("mediaGroup",group(n,text(board,"id","")+":"));
        }
    }
    public static CanvasMediaAction action(JsonObject n) {
        if(text(n,"effect","").equals("scene_entry"))return new CanvasMediaAction("scene_entry","","",text(n,"sceneMode","replace"),"sceneentry",0,false,0,0,100,100,1,"contain",5,null,null,"","restart",0,0,null,null,null,text(n,"sceneAnimation",""));
        String effect=text(n,"effect","audio");boolean bgm=effect.equals("bgm"),control=effect.equals("media_control"),animation=effect.equals("animation");
        if(!Set.of("audio","video","animation","image","bgm","media_control").contains(effect))throw new IllegalArgumentException("不支持的视听子卡");
        String mode=text(n,"mediaMode",control?"stop":"replace");
        if(control&&!Set.of("stop","pause","resume").contains(mode))throw new IllegalArgumentException("播放控制请选择暂停、继续或停止");
        String group=text(n,"mediaGroup","");
        if(group.equals("card"))group=group(n,"");
        return new CanvasMediaAction(bgm||control?"audio":animation?"video":effect,text(n,"mediaResource",""),text(n,"mediaHash",""),mode,
                text(n,"mediaChannel",bgm?"bgm":"main"),animation?0:number(n,"mediaVolume",1),flag(n,"mediaLoop",bgm),
                number(n,"mediaX",0),number(n,"mediaY",0),number(n,"mediaWidth",100),number(n,"mediaHeight",100),
                number(n,"mediaOpacity",1),text(n,"mediaFit",animation?"contain":"cover"),number(n,"mediaDuration",5),null,null,
                group,text(n,"mediaRepeat",bgm?"ignore":"restart"),number(n,"mediaFadeIn",0),number(n,"mediaFadeOut",0),animation?null:ExternalAudioEffects.settings(n),null,animation?new com.reality.core.creator.media.CanvasAnimationLayout(number(n,"animationWidth",512),number(n,"animationHeight",512),text(n,"animationAnchor","center"),number(n,"animationX",0),number(n,"animationY",0)):null);
    }
    private static String group(JsonObject n,String prefix){String host=text(n,"effectHostId","");if(host.isEmpty())host=text(n,"id","");return "card-"+UUID.nameUUIDFromBytes((prefix+host).getBytes(StandardCharsets.UTF_8));}
    private static String text(JsonObject n,String key,String fallback){return n.has(key)&&!n.get(key).isJsonNull()?n.get(key).getAsString():fallback;}
    private static double number(JsonObject n,String key,double fallback){return n.has(key)?n.get(key).getAsDouble():fallback;}
    private static boolean flag(JsonObject n,String key,boolean fallback){return n.has(key)?n.get(key).getAsBoolean():fallback;}
    private ExternalMediaActions(){}
}

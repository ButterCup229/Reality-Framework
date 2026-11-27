package com.reality.core.creator.media;

import com.reality.core.creator.graph.StudioDataInput;

import java.util.Set;

/** Screen-only playback. Channels belong to their originating rule, not vanilla sound. */
public record CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,
                                double volume,boolean loop,double x,double y,double width,double height,
                                double opacity,String fit,double duration,CanvasScreenEffect screen,CanvasVoiceAction voice,
                                String group,String repeat,double fadeIn,double fadeOut,AudioEffectSettings audioEffects,CanvasGameSoundEffect gameSound,CanvasAnimationLayout animation,String scene) {
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit,double duration,CanvasScreenEffect screen,CanvasVoiceAction voice,String group,String repeat,double fadeIn,double fadeOut,AudioEffectSettings audioEffects,CanvasGameSoundEffect gameSound,CanvasAnimationLayout animation){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen,voice,group,repeat,fadeIn,fadeOut,audioEffects,gameSound,animation,null);}
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit,double duration,CanvasScreenEffect screen,CanvasVoiceAction voice,String group,String repeat,double fadeIn,double fadeOut,AudioEffectSettings audioEffects,CanvasGameSoundEffect gameSound){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen,voice,group,repeat,fadeIn,fadeOut,audioEffects,gameSound,null);}
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit,double duration,CanvasScreenEffect screen,CanvasVoiceAction voice,String group,String repeat,double fadeIn,double fadeOut){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen,voice,group,repeat,fadeIn,fadeOut,null,null);}
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit,double duration,CanvasScreenEffect screen,CanvasVoiceAction voice){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen,voice,"","restart",0,0);}
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit,double duration,CanvasScreenEffect screen){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen,null);}
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit,double duration){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,null);}
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,5);}
    public CanvasMediaAction {
        if("scene_entry".equals(kind)){
            if(scene==null||!Set.of("replace","stop").contains(mode)||mode.equals("replace")&&!scene.matches("(shot|clip)/[a-zA-Z0-9_-]{1,96}"))throw new IllegalArgumentException("场景演出请选择播放或停止，动画 ID 为 shot/名称 或 clip/名称");
            if(screen!=null||voice!=null||gameSound!=null||animation!=null||audioEffects!=null||loop||volume!=0||fadeIn!=0||fadeOut!=0)throw new IllegalArgumentException("SceneEntry 演出使用自身镜头与播放设置");
            if(mode.equals("stop"))scene="";
            resource="";hash="";
        }else if(scene!=null)throw new IllegalArgumentException("场景动画 ID 仅用于场景演出子卡");
        if(animation!=null&&(!"video".equals(kind)||screen!=null||voice!=null||gameSound!=null||audioEffects!=null||volume!=0))throw new IllegalArgumentException("动画使用独立像素布局及无声帧素材");
        group=group==null?"":group;repeat=repeat==null?"restart":repeat;
        if(!group.matches("[A-Za-z0-9_.-]{0,64}")||!Set.of("restart","ignore","queue").contains(repeat))throw new IllegalArgumentException("媒体同步组或重复触发方式无效");
        if(!Set.of("audio","video","image","screen","voice","game_sound","scene_entry").contains(kind)||!Set.of("overlay","replace","queue","stop","pause","resume").contains(mode)
                ||channel==null||!channel.matches("[A-Za-z0-9_.-]{1,64}"))throw new IllegalArgumentException("媒体类型、播放方式或通道无效");
        if(kind.equals("voice")!=(voice!=null)||voice!=null&&(screen!=null||loop||volume!=0||!Set.of("replace","stop").contains(mode)))throw new IllegalArgumentException("语音控制不使用素材或播放队列");
        if(kind.equals("game_sound")!=(gameSound!=null)||gameSound!=null&&(screen!=null||voice!=null||audioEffects!=null||loop||volume!=0||!Set.of("replace","stop").contains(mode)))throw new IllegalArgumentException("游戏声音控制不使用素材或播放队列");
        if(audioEffects!=null&&!Set.of("audio","video").contains(kind))throw new IllegalArgumentException("音轨处理只用于音频、BGM和视频");
        if(audioEffects!=null)audioEffects.validateMediaStream();
        if(kind.equals("screen")&&(screen==null||screen.type().equals("image")))throw new IllegalArgumentException("缺少屏幕效果配置");
        if(screen!=null&&(!mode.equals("replace")||loop||volume!=0||!kind.equals(screen.type().equals("image")?"image":"screen")))throw new IllegalArgumentException("屏幕效果独立维护，不使用媒体播放队列或音轨");
        if(!Set.of("stop","pause","resume").contains(mode)&&!kind.equals("screen")&&!kind.equals("voice")&&!kind.equals("game_sound")&&!kind.equals("scene_entry")&&(hash==null||!hash.matches("[a-f0-9]{64}")||!("reality:media/"+hash+".rfm").equals(resource)))throw new IllegalArgumentException("请先导入视听素材");
        if(kind.equals("screen")||kind.equals("voice")||kind.equals("game_sound")){resource="";hash="";}
        if(Set.of("stop","pause","resume").contains(mode)){resource="";hash="";}
        if(!kind.equals("image")&&screen==null&&voice==null&&gameSound==null)duration=5;
        for(double v:new double[]{volume,x,y,width,height,opacity,duration,fadeIn,fadeOut})if(!Double.isFinite(v))throw new IllegalArgumentException("媒体参数必须为有限数值");
        if(fadeIn<0||fadeIn>60||fadeOut<0||fadeOut>60)throw new IllegalArgumentException("媒体淡入淡出时间为 0–60 秒");
        if(duration<=0||duration>86400)throw new IllegalArgumentException("图片显示时长须大于 0 且不超过 86400 秒；需常驻可启用循环");
        if(volume<0||volume>1||opacity<0||opacity>1||x<0||x>100||y<0||y>100||width<=0||width>100||height<=0||height>100
                ||!Set.of("contain","cover","stretch").contains(fit))throw new IllegalArgumentException("媒体音量和透明度为 0–1，屏幕位置与大小为百分比");
    }
    public CanvasMediaAction resolved(StudioDataInput.Context context){return screen==null?this:new CanvasMediaAction(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen.resolve(context),voice,group,repeat,fadeIn,fadeOut,audioEffects,gameSound,animation,scene);}
    public CanvasMediaAction mapScreenInput(java.util.function.UnaryOperator<StudioDataInput> mapper){return screen==null?this:new CanvasMediaAction(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen.mapInput(mapper),voice,group,repeat,fadeIn,fadeOut,audioEffects,gameSound,animation,scene);}
    public CanvasMediaAction gameSoundPriority(int priority){return gameSound==null?this:new CanvasMediaAction(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen,voice,group,repeat,fadeIn,fadeOut,audioEffects,new CanvasGameSoundEffect(gameSound.sustained(),priority,gameSound.settings(),gameSound.categories(),gameSound.voiceDirection()),animation,scene);}
    /** Keep pre-animation behavior signatures stable for existing content. */
    @Override public String toString(){
        return "CanvasMediaAction[kind="+kind+", resource="+resource+", hash="+hash+", mode="+mode+", channel="+channel+", volume="+volume+", loop="+loop+", x="+x+", y="+y+", width="+width+", height="+height+", opacity="+opacity+", fit="+fit+", duration="+duration+", screen="+screen+", voice="+voice+", group="+group+", repeat="+repeat+", fadeIn="+fadeIn+", fadeOut="+fadeOut+", audioEffects="+audioEffects+", gameSound="+gameSound+(animation==null?"":", animation="+animation)+(scene==null?"":", scene="+scene)+"]";
    }
    public boolean sustained(){return screen!=null&&screen.sustained()||voice!=null&&voice.sustained()&&!mode.equals("stop")||gameSound!=null&&gameSound.sustained()&&!mode.equals("stop");}
    public boolean hasResource(){return !control()&&!kind.equals("screen")&&!kind.equals("voice")&&!kind.equals("game_sound")&&!kind.equals("scene_entry");}
    public boolean control(){return Set.of("stop","pause","resume").contains(mode);}
}

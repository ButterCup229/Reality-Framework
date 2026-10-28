package com.reality.core.creator.media;

import com.reality.core.creator.graph.StudioDataInput;

import java.util.Set;

/** Screen-only playback. Channels belong to their originating rule, not vanilla sound. */
public record CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,
                                double volume,boolean loop,double x,double y,double width,double height,
                                double opacity,String fit,double duration,CanvasScreenEffect screen,CanvasVoiceAction voice,
                                String group,String repeat,double fadeIn,double fadeOut) {
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit,double duration,CanvasScreenEffect screen,CanvasVoiceAction voice){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen,voice,"","restart",0,0);}
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit,double duration,CanvasScreenEffect screen){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen,null);}
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit,double duration){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,null);}
    public CanvasMediaAction(String kind,String resource,String hash,String mode,String channel,double volume,boolean loop,double x,double y,double width,double height,double opacity,String fit){this(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,5);}
    public CanvasMediaAction {
        group=group==null?"":group;repeat=repeat==null?"restart":repeat;
        if(!group.matches("[A-Za-z0-9_.-]{0,64}")||!Set.of("restart","ignore","queue").contains(repeat))throw new IllegalArgumentException("媒体同步组或重复触发方式无效");
        if(!Set.of("audio","video","image","screen","voice").contains(kind)||!Set.of("overlay","replace","queue","stop","pause","resume").contains(mode)
                ||channel==null||!channel.matches("[A-Za-z0-9_.-]{1,64}"))throw new IllegalArgumentException("媒体类型、播放方式或通道无效");
        if(kind.equals("voice")!=(voice!=null)||voice!=null&&(screen!=null||loop||volume!=0||!Set.of("replace","stop").contains(mode)))throw new IllegalArgumentException("语音控制不使用素材或播放队列");
        if(kind.equals("screen")&&(screen==null||!screen.type().equals("vignette")))throw new IllegalArgumentException("缺少屏幕暗角配置");
        if(screen!=null&&(!mode.equals("replace")||loop||volume!=0||!kind.equals(screen.type().equals("image")?"image":"screen")))throw new IllegalArgumentException("屏幕效果独立维护，不使用媒体播放队列或音轨");
        if(!Set.of("stop","pause","resume").contains(mode)&&!kind.equals("screen")&&!kind.equals("voice")&&(hash==null||!hash.matches("[a-f0-9]{64}")||!("reality:media/"+hash+".rfm").equals(resource)))throw new IllegalArgumentException("请先导入视听素材");
        if(kind.equals("screen")||kind.equals("voice")){resource="";hash="";}
        if(Set.of("stop","pause","resume").contains(mode)){resource="";hash="";}
        if(!kind.equals("image")&&screen==null&&voice==null)duration=5;
        for(double v:new double[]{volume,x,y,width,height,opacity,duration,fadeIn,fadeOut})if(!Double.isFinite(v))throw new IllegalArgumentException("媒体参数必须为有限数值");
        if(fadeIn<0||fadeIn>60||fadeOut<0||fadeOut>60)throw new IllegalArgumentException("媒体淡入淡出时间为 0–60 秒");
        if(duration<=0||duration>86400)throw new IllegalArgumentException("图片显示时长须大于 0 且不超过 86400 秒；需常驻可启用循环");
        if(volume<0||volume>1||opacity<0||opacity>1||x<0||x>100||y<0||y>100||width<=0||width>100||height<=0||height>100
                ||!Set.of("contain","cover","stretch").contains(fit))throw new IllegalArgumentException("媒体音量和透明度为 0–1，屏幕位置与大小为百分比");
    }
    public CanvasMediaAction resolved(StudioDataInput.Context context){return screen==null?this:new CanvasMediaAction(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen.resolve(context),voice,group,repeat,fadeIn,fadeOut);}
    public CanvasMediaAction mapScreenInput(java.util.function.UnaryOperator<StudioDataInput> mapper){return screen==null?this:new CanvasMediaAction(kind,resource,hash,mode,channel,volume,loop,x,y,width,height,opacity,fit,duration,screen.mapInput(mapper),voice,group,repeat,fadeIn,fadeOut);}
    public boolean sustained(){return screen!=null&&screen.sustained()||voice!=null&&voice.sustained()&&!mode.equals("stop");}
    public boolean hasResource(){return !control()&&!kind.equals("screen")&&!kind.equals("voice");}
    public boolean control(){return Set.of("stop","pause","resume").contains(mode);}
}

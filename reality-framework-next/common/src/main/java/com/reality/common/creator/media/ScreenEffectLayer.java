package com.reality.common.creator.media;

import com.reality.core.creator.media.CanvasMediaAction;

/** One leased overlay; renewals do not restart its animation or fade. Driven by unpaused time. */
public final class ScreenEffectLayer {
    private CanvasMediaAction action;
    private double time,expires,from,to,blendStart,blendDuration;
    private boolean fading;
    public ScreenEffectLayer(CanvasMediaAction action){renew(action);}
    public CanvasMediaAction action(){return action;}
    public void renew(CanvasMediaAction next){
        if(next.screen()==null||next.screen().input()!=null)throw new IllegalArgumentException("屏幕效果必须先在服务器求值");
        double current=strength(time);boolean changed=action==null||to!=next.screen().intensity()||fading;
        action=next;expires=time+next.duration();fading=false;
        if(changed){from=current;to=next.screen().intensity();blendStart=time;blendDuration=to>=from?next.screen().fadeIn():next.screen().fadeOut();}
    }
    public void advance(double seconds){
        if(!Double.isFinite(seconds)||seconds<0)throw new IllegalArgumentException("时间增量无效");
        time+=seconds;
        if(!fading&&time>=expires){from=strength(expires);to=0;blendStart=expires;blendDuration=action.screen().fadeOut();fading=true;}
    }
    private double strength(double at){double t=blendDuration==0?1:Math.max(0,Math.min(1,(at-blendStart)/blendDuration));t=t*t*(3-2*t);return from+(to-from)*t;}
    public double opacity(){return strength(time)*action.screen().modulation(time);}
    public boolean expired(){return fading&&time>=expires+action.screen().fadeOut();}
}

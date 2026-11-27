package com.reality.core.creator.media;

import com.reality.core.creator.graph.StudioDataInput;

import java.util.Set;

/** Generic screen-space appearance. No camera, controls, health or hard-coded gameplay values. */
public record CanvasScreenEffect(String type,boolean sustained,double intensity,StudioDataInput input,
        double inputFrom,double inputTo,double strengthFrom,double strengthTo,int color,double edge,
        String motion,double period,double amplitude,double fadeIn,double fadeOut,Double saturation) {
    public CanvasScreenEffect(String type,boolean sustained,double intensity,StudioDataInput input,
            double inputFrom,double inputTo,double strengthFrom,double strengthTo,int color,double edge,
            String motion,double period,double amplitude,double fadeIn,double fadeOut) {
        this(type,sustained,intensity,input,inputFrom,inputTo,strengthFrom,strengthTo,color,edge,motion,period,amplitude,fadeIn,fadeOut,null);
    }
    public CanvasScreenEffect {
        if ("filter".equals(type)) {
            if (saturation == null || !Double.isFinite(saturation) || saturation < 0 || saturation > 2)
                throw new IllegalArgumentException("滤镜饱和度必须在 0–2 之间");
        } else if (saturation != null) throw new IllegalArgumentException("只有滤镜使用饱和度");
        if(!Set.of("vignette","image","filter").contains(type)||!Set.of("none","breathe","pulse").contains(motion)||color<0||color>0xffffff)throw new IllegalArgumentException("屏幕效果类型、颜色或节奏无效");
        for(double v:new double[]{intensity,inputFrom,inputTo,strengthFrom,strengthTo,edge,period,amplitude,fadeIn,fadeOut})if(!Double.isFinite(v))throw new IllegalArgumentException("屏幕效果参数必须为有限数值");
        for(double v:new double[]{intensity,strengthFrom,strengthTo,amplitude})if(v<0||v>1)throw new IllegalArgumentException("强度与节奏幅度须为 0–1");
        if(input!=null&&inputFrom==inputTo||edge<=0||edge>50||period<.1||period>3600||fadeIn<0||fadeIn>60||fadeOut<0||fadeOut>60)throw new IllegalArgumentException("数值映射端点不能相同；边缘宽度 0–50%，节奏周期 0.1–3600 秒，渐变 0–60 秒");
    }
    public CanvasScreenEffect resolve(StudioDataInput.Context context){
        if(input==null)return this;var value=input.read(context);double strength=0;
        if(value.isPresent()){
            double x=value.getAsDouble(),t=(x-inputFrom)/(inputTo-inputFrom);
            // A finite input range can still overflow during subtraction.
            if(!Double.isFinite(t))t=(x/2-inputFrom/2)/(inputTo/2-inputFrom/2);
            strength=strengthFrom+Math.max(0,Math.min(1,t))*(strengthTo-strengthFrom);
        }
        return new CanvasScreenEffect(type,sustained,strength,null,inputFrom,inputTo,strengthFrom,strengthTo,color,edge,motion,period,amplitude,fadeIn,fadeOut,saturation);
    }
    public double modulation(double seconds){double phase=2*Math.PI*seconds/period;
        return switch(motion){case "breathe"->1-amplitude*(.5+.5*Math.sin(phase));case "pulse"->1-amplitude+amplitude*Math.pow(Math.max(0,Math.sin(phase)),6);default->1;};}
    public CanvasScreenEffect mapInput(java.util.function.UnaryOperator<StudioDataInput> mapper){return input==null?this:new CanvasScreenEffect(type,sustained,intensity,mapper.apply(input),inputFrom,inputTo,strengthFrom,strengthTo,color,edge,motion,period,amplitude,fadeIn,fadeOut,saturation);}
}

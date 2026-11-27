package com.reality.core.creator.media;

import java.util.Set;

/** Physical screen pixels. The complete frame canvas shares one stable anchor across frames. */
public record CanvasAnimationLayout(double width,double height,String anchor,double offsetX,double offsetY) {
    public record Bounds(int x,int y,int width,int height){}
    public CanvasAnimationLayout {
        for(double value:new double[]{width,height,offsetX,offsetY})if(!Double.isFinite(value)||Math.abs(value)>1_000_000)throw new IllegalArgumentException("动画尺寸或位置超出有效像素范围");
        if(width<=0||height<=0||anchor==null||!Set.of("top_left","top","top_right","left","center","right","bottom_left","bottom","bottom_right").contains(anchor))throw new IllegalArgumentException("动画大小须大于 0，并选择屏幕锚点");
    }
    public Bounds bounds(int screenWidth,int screenHeight,double guiScale){
        if(screenWidth<1||screenHeight<1||!Double.isFinite(guiScale)||guiScale<=0)throw new IllegalArgumentException("Invalid screen geometry");
        double horizontal=switch(anchor){case "top_left","left","bottom_left"->0;case "top_right","right","bottom_right"->1;default->.5;};
        double vertical=switch(anchor){case "top_left","top","top_right"->0;case "bottom_left","bottom","bottom_right"->1;default->.5;};
        return new Bounds((int)Math.round(((screenWidth-width)*horizontal+offsetX)/guiScale),
                (int)Math.round(((screenHeight-height)*vertical+offsetY)/guiScale),
                Math.max(1,(int)Math.round(width/guiScale)),Math.max(1,(int)Math.round(height/guiScale)));
    }
}

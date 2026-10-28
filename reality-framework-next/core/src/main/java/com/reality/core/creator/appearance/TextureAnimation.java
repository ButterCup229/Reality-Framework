package com.reality.core.creator.appearance;
import java.util.*;

/** Row-major sprite sheet, one duration per frame in game ticks. */
public record TextureAnimation(int frameWidth,int frameHeight,List<Integer> ticks){
    public TextureAnimation{
        ticks=List.copyOf(ticks);
        if(frameWidth<1||frameHeight<1||frameWidth>4096||frameHeight>4096||ticks.size()<2||ticks.size()>120||ticks.stream().anyMatch(t->t==null||t<1||t>12000)||ticks.stream().mapToInt(Integer::intValue).sum()>120000)throw new IllegalArgumentException("动画贴图帧尺寸、帧数或时间无效");
    }
    public void validateSheet(int width,int height){long cells=(long)(width/frameWidth)*(height/frameHeight);if(width%frameWidth!=0||height%frameHeight!=0||cells<ticks.size()||cells>=ticks.size()+width/frameWidth)throw new IllegalArgumentException("动画贴图帧与图集尺寸不一致");}
    public int frame(long time){long at=Math.floorMod(time,ticks.stream().mapToInt(Integer::intValue).sum());for(int i=0;i<ticks.size();i++){at-=ticks.get(i);if(at<0)return i;}return 0;}
}

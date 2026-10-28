package com.reality.neoforge.client.ui.hud;

import java.util.ArrayList;
import java.util.List;

/** Bounded vanilla-sized badges. Overflow remains available in the detailed player panel. */
public final class StatusHudLayout {
    public static final int SIZE=24,STEP=25;
    public record Slot(int index,int x,int y,int omitted){
        public boolean contains(double mx,double my){return mx>=x&&mx<x+SIZE&&my>=y&&my<y+SIZE;}
    }
    /** Container screens reserve their own top strip, leaving recipe and item-browser sidebars alone. */
    public static List<Slot> layoutInBounds(int left,int top,int right,int bottom,int rowLimit,int entries,int serverOmitted){
        if(left<0||top<0||right<=left||bottom<=top)return List.of();
        return layout(right-left,bottom-top,0,rowLimit,entries,serverOmitted).stream()
                .map(slot->new Slot(slot.index(),slot.x()+left,slot.y()+top,slot.omitted())).toList();
    }
    public static List<Slot> layout(int width,int height,int top,int rowLimit,int entries,int serverOmitted){
        if(entries<0||serverOmitted<0||rowLimit<1||width<SIZE+2||height-top<SIZE)return List.of();
        int columns=Math.min(8,(width-1)/STEP),rows=Math.min(2,Math.min(rowLimit,(height-top+1)/STEP));
        if(columns==0||rows==0)return List.of();
        int capacity=columns*rows;boolean overflow=(long)entries+serverOmitted>capacity;
        // Reserve the last slot for every omitted entry, including server-side truncation.
        if(serverOmitted>0)overflow=true;
        int visible=Math.min(entries,capacity-(overflow?1:0));
        var slots=new ArrayList<Slot>(visible+(overflow?1:0));
        for(int i=0;i<visible;i++)slots.add(new Slot(i,width-1-STEP*(i%columns+1),top+STEP*(i/columns),0));
        if(overflow){int i=visible;slots.add(new Slot(-1,width-1-STEP*(i%columns+1),top+STEP*(i/columns),(int)Math.min(Integer.MAX_VALUE,(long)entries-visible+serverOmitted)));}
        return List.copyOf(slots);
    }
    private StatusHudLayout(){}
}

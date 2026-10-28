package com.reality.core.creator.trigger;
import java.util.Set;

/** Item-local elapsed game ticks; stored with the physical item, never with an inventory slot. */
public record CanvasTimer(String timerMode,String timeUnit,long interval,long delay,long repeat,int dayTime,int windowStart,int windowEnd){
    public CanvasTimer{
        if(!Set.of("interval","once","daily","window").contains(timerMode)||!Set.of("tick","second","day").contains(timeUnit)||interval<1||delay<0||repeat<0||dayTime<0||dayTime>23999||windowStart<0||windowStart>23999||windowEnd<0||windowEnd>23999)throw new IllegalArgumentException("定时功能参数无效");
        long scale=scale(timeUnit);Math.multiplyExact(interval,scale);Math.multiplyExact(delay,scale);
    }
    private static long scale(String unit){return switch(unit){case "second"->20;case "day"->24000;default->1;};}
    public boolean due(long elapsed,long worldDayTime,long count,Long last){
        return due(elapsed,worldDayTime,count,last,null);
    }
    public boolean due(long elapsed,long worldDayTime,long count,Long last,Long lastDay){
        if(elapsed<0||Long.valueOf(elapsed).equals(last)||repeat>0&&count>=repeat)return false;
        long clock=Math.floorMod(worldDayTime,24000),wait=Math.multiplyExact(delay,scale(timeUnit));
        if(timerMode.equals("daily"))return clock==dayTime&&!Long.valueOf(Math.floorDiv(worldDayTime,24000)).equals(lastDay);
        if(timerMode.equals("once"))return elapsed>=wait&&count==0;
        if(elapsed<wait||elapsed==0&&wait==0||(elapsed-wait)%Math.multiplyExact(interval,scale(timeUnit))!=0)return false;
        return !timerMode.equals("window")||(windowStart<=windowEnd?clock>=windowStart&&clock<=windowEnd:clock>=windowStart||clock<=windowEnd);
    }
    /** Next elapsed tick worth checking, strictly after this observation. World clocks may jump. */
    public long nextCheck(long elapsed,long count){
        if(repeat>0&&count>=repeat||timerMode.equals("once")&&count>0)return Long.MAX_VALUE;
        if(elapsed==Long.MAX_VALUE)return Long.MAX_VALUE;
        long wait=Math.multiplyExact(delay,scale(timeUnit));
        if(timerMode.equals("daily"))return elapsed+1;
        if(elapsed<wait)return wait;
        if(timerMode.equals("once"))return elapsed+1;
        long period=Math.multiplyExact(interval,scale(timeUnit)),distance=period-Math.floorMod(elapsed-wait,period);
        return elapsed>Long.MAX_VALUE-distance?Long.MAX_VALUE:elapsed+distance;
    }
}

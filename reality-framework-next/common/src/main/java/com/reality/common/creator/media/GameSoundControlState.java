package com.reality.common.creator.media;

import com.reality.core.creator.media.*;
import java.util.*;

/** Per-client bus leases. Owner advances paused game time, publishes immutable settings to
 * the sound thread, and clears on disconnect. Stable sustain refreshes never steal priority. */
public final class GameSoundControlState {
    private record Key(String source,String channel) {}
    private record Lease(CanvasGameSoundEffect effect,long order,double expires) {}
    private final Map<Key,Lease> leases=new HashMap<>();
    private long sequence;
    private double clock;
    public void apply(String source,CanvasMediaAction action) {
        var effect=Objects.requireNonNull(action.gameSound());var key=new Key(Objects.requireNonNull(source),action.channel());
        if(action.mode().equals("stop")){leases.remove(key);return;}
        var old=leases.get(key);
        if(old==null&&leases.size()>=64)throw new IllegalArgumentException("游戏声音覆盖最多 64 层");
        long order=old!=null&&old.effect().equals(effect)?old.order():++sequence;
        leases.put(key,new Lease(effect,order,clock+action.duration()));
    }
    public void advance(double seconds){
        if(!Double.isFinite(seconds)||seconds<0)throw new IllegalArgumentException("Invalid audio clock");
        clock+=seconds;leases.values().removeIf(v->v.expires()<=clock);
    }
    public AudioEffectSettings current(){
        return current("master");
    }
    public AudioEffectSettings current(String category){
        String direction=category.equals("voice_chat_send")?"send":category.equals("voice_chat_receive")||category.equals("voice_chat")?"receive":null;
        return leases.values().stream().filter(l->l.effect().categories().contains(direction==null?category:"voice_chat")&&(direction==null||l.effect().voiceDirection().equals("both")||l.effect().voiceDirection().equals(direction))).max(Comparator.comparingInt((Lease l)->l.effect().priority()).thenComparingLong(Lease::order))
                .map(l->l.effect().settings()).orElse(AudioEffectSettings.DEFAULT);
    }
    public Map<String,AudioEffectSettings> snapshot(){
        if(leases.isEmpty())return Map.of();var result=new HashMap<String,AudioEffectSettings>();
        for(String category:CanvasGameSoundEffect.CATEGORIES){var value=current(category);if(!value.bypass())result.put(category,value);}
        for(String direction:List.of("voice_chat_send","voice_chat_receive")){var value=current(direction);if(!value.bypass())result.put(direction,value);}
        return Map.copyOf(result);
    }
    public void stopSource(String source){leases.keySet().removeIf(k->k.source().equals(source));}
    public void clear(){leases.clear();clock=0;sequence=0;}
}

package com.reality.neoforge.client.media;

import com.reality.common.creator.media.GameSoundControlState;
import com.reality.core.creator.media.*;

/** Client game thread owns leases; the sound executor only reads this immutable snapshot. */
public final class ClientGameSoundEffects {
    private static final GameSoundControlState controls=new GameSoundControlState();
    private static volatile java.util.Map<String,AudioEffectSettings> current=java.util.Map.of();
    private static long lastCapacityWarning;
    public static AudioEffectSettings current(String category){return current.getOrDefault(category,AudioEffectSettings.DEFAULT);}
    static void accept(String source,CanvasMediaAction action){
        try{controls.apply(source,action);current=controls.snapshot();}
        catch(IllegalArgumentException error){
            // A saturated client must retain existing leases instead of failing the packet task.
            long now=System.nanoTime();if(lastCapacityWarning==0||now-lastCapacityWarning>5_000_000_000L){lastCapacityWarning=now;com.reality.neoforge.RealityMod.LOGGER.warn("声音控制未加入：{}",error.getMessage());}
        }
    }
    static void update(double seconds){controls.advance(seconds);current=controls.snapshot();}
    static void stopSource(String source){controls.stopSource(source);current=controls.snapshot();}
    static void clear(){controls.clear();current=java.util.Map.of();lastCapacityWarning=0;ClientAudioSidechains.BUS.clear();}
    private ClientGameSoundEffects(){}
}

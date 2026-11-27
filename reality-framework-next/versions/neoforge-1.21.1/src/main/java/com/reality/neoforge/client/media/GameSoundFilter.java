package com.reality.neoforge.client.media;

import com.reality.core.creator.media.AudioEffectSettings;
import java.util.*;
import org.lwjgl.openal.*;

/** One MC Channel in one OpenAL context. Called on that context's sound executor.
 * Foreign direct-filter parameters are snapshots, never borrowed mutable filter handles.
 * Auxiliary/reverb sends belong to the original mod and are not modified here. */
public final class GameSoundFilter {
    private static final Map<ALCapabilities,Map<Integer,GameSoundFilter>> SOURCES=new IdentityHashMap<>();
    private final int source;
    private final ALCapabilities context;
    private AudioEffectSettings applied=AudioEffectSettings.DEFAULT;
    private float environmentGain=1,environmentHF=1;
    private int filter;
    private boolean released;
    public GameSoundFilter(int source){
        this.source=source;context=AL.getCapabilities();
        synchronized(SOURCES){SOURCES.computeIfAbsent(context,k->new HashMap<>()).put(source,this);}
    }
    /** Compatibility callback after the foreign mod has installed its direct filter.
     * Numeric source IDs alone are not identities: voice chat may have another context. */
    public static void environment(int source,float gain,float highFrequency){
        GameSoundFilter owner;
        synchronized(SOURCES){var sources=SOURCES.get(AL.getCapabilities());owner=sources==null?null:sources.get(source);}
        if(owner!=null)owner.environmentUpdated(gain,highFrequency);
    }
    private synchronized void environmentUpdated(float gain,float highFrequency){
        if(released)return;
        if(!Float.isFinite(gain)||!Float.isFinite(highFrequency))return;
        environmentGain=Math.clamp(gain,0,1);environmentHF=Math.clamp(highFrequency,0,1);
        // The foreign filter was just attached. With no contribution we relinquish ours;
        // otherwise rebuild the product using its latest values, not an old snapshot.
        if(applied.chain().effects().isEmpty()){deleteOwned();return;}
        applyFilter();
    }
    public void update(float baseGain,String category){update(baseGain,ClientGameSoundEffects.current(category));}
    synchronized void update(float baseGain,AudioEffectSettings settings){
        if(released)return;
        if(settings.equals(applied))return;
        applied=settings;AL10.alSourcef(source,AL10.AL_GAIN,(float)(baseGain*settings.gain()));
        if(!context.ALC_EXT_EFX)return;
        // No filter was taken over: leave other providers' filters untouched.
        if(filter==0&&settings.chain().effects().isEmpty())return;
        applyFilter();
    }
    private void applyFilter(){
        double low=0,high=0;
        for(var effect:applied.chain().effects()){
            if(effect.type().equals("lowpass"))low=effect.parameters().get("cutoffHz");
            if(effect.type().equals("highpass"))high=effect.parameters().get("cutoffHz");
        }
        float hf=environmentHF*(low==0?1:hf(low));
        if(low==0&&high==0&&environmentGain==1&&hf==1){
            if(filter!=0){AL10.alSourcei(source,EXTEfx.AL_DIRECT_FILTER,EXTEfx.AL_FILTER_NULL);deleteOwned();}return;
        }
        if(filter==0)filter=EXTEfx.alGenFilters();
        if(high!=0){
            EXTEfx.alFilteri(filter,EXTEfx.AL_FILTER_TYPE,EXTEfx.AL_FILTER_BANDPASS);
            EXTEfx.alFilterf(filter,EXTEfx.AL_BANDPASS_GAIN,environmentGain);
            EXTEfx.alFilterf(filter,EXTEfx.AL_BANDPASS_GAINHF,hf);
            EXTEfx.alFilterf(filter,EXTEfx.AL_BANDPASS_GAINLF,lf(high));
        }else{
            EXTEfx.alFilteri(filter,EXTEfx.AL_FILTER_TYPE,EXTEfx.AL_FILTER_LOWPASS);
            EXTEfx.alFilterf(filter,EXTEfx.AL_LOWPASS_GAIN,environmentGain);
            EXTEfx.alFilterf(filter,EXTEfx.AL_LOWPASS_GAINHF,hf);
        }
        AL10.alSourcei(source,EXTEfx.AL_DIRECT_FILTER,filter);
    }
    private static float hf(double cutoff){return (float)(1/Math.sqrt(1+Math.pow(5000/cutoff,2)));}
    private static float lf(double cutoff){return (float)(1/Math.sqrt(1+Math.pow(cutoff/250,2)));}
    private void deleteOwned(){if(filter!=0){EXTEfx.alDeleteFilters(filter);filter=0;}}
    public synchronized void release(){
        if(released)return;released=true;
        synchronized(SOURCES){var sources=SOURCES.get(context);if(sources!=null){sources.remove(source,this);if(sources.isEmpty())SOURCES.remove(context);}}
        if(filter!=0){AL10.alSourcei(source,EXTEfx.AL_DIRECT_FILTER,EXTEfx.AL_FILTER_NULL);deleteOwned();}
    }
}

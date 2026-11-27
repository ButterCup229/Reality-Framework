package com.reality.neoforge.compat.voice;

import com.reality.core.creator.media.AudioEffectChain;

/** Immutable audio-thread snapshot; separate from personal Voice Chat settings and O volume. */
public final class ClientVoiceState {
    public record State(boolean send, boolean receive, double inputGain, double outputGain,
                        double inputPitch, double outputPitch, AudioEffectChain inputEffects, AudioEffectChain outputEffects) {
        public State(boolean send,boolean receive,double inputGain,double outputGain,double inputPitch,double outputPitch){this(send,receive,inputGain,outputGain,inputPitch,outputPitch,AudioEffectChain.EMPTY,AudioEffectChain.EMPTY);}
        public State(boolean send,boolean receive,double inputGain,double outputGain){this(send,receive,inputGain,outputGain,0,0);}
        public State {
            java.util.Objects.requireNonNull(inputEffects);java.util.Objects.requireNonNull(outputEffects);
            if (!Double.isFinite(inputGain) || !Double.isFinite(outputGain) || inputGain < 0 || inputGain > 4 || outputGain < 0 || outputGain > 4)
                throw new IllegalArgumentException("Invalid voice gain");
            if (!Double.isFinite(inputPitch) || !Double.isFinite(outputPitch) || Math.abs(inputPitch)>12 || Math.abs(outputPitch)>12)
                throw new IllegalArgumentException("Invalid voice pitch");
        }
    }
    public static final State DEFAULT = new State(true,true,1,1);
    record Snapshot(State state,long revision) {}
    private static volatile Snapshot current = new Snapshot(DEFAULT,0);
    public static State get() { return current.state(); }
    static Snapshot snapshot() { return current; }
    public static synchronized void set(State value) {
        java.util.Objects.requireNonNull(value);
        if(!value.equals(current.state()))current=new Snapshot(value,current.revision()+1);
    }
    public static synchronized void clear() { current = new Snapshot(DEFAULT,current.revision()+1); }
    private ClientVoiceState() {}
}

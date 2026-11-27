package com.reality.neoforge.compat.voice;

/** Simple Voice Chat uses 48 kHz mono. The shared processor also serves media audio. */
public final class VoicePitchShifter {
    public static final int SAMPLE_RATE=48000;
    public static final double MIN_SEMITONES=-12, MAX_SEMITONES=12;
    private final com.reality.common.creator.media.PcmPitchShifter delegate=new com.reality.common.creator.media.PcmPitchShifter(SAMPLE_RATE);
    public short[] process(short[] input,double semitones){return delegate.process(input,semitones);}
    public void reset(){delegate.reset();}
}

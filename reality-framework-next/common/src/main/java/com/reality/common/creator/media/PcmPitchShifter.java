package com.reality.common.creator.media;

import java.util.Arrays;
import java.util.Objects;

/**
 * Streaming mono PCM pitch shifter shared by media playback and voice.
 *
 * <p>Two moving read heads crossfade through a fixed 50 ms delay window. Their
 * read speed changes pitch, while their wraps keep the output on the original
 * time line: every input sample produces exactly one output sample. This is not
 * a resampler that changes the duration or grows a playback queue.</p>
 *
 * <p>The delay varies from 2 samples to 50 ms plus 2 samples (2402 at 48 kHz); startup includes
 * silence while the history fills. Overlapping grains can color speech and
 * transients, especially at octave shifts. This inexpensive effect is not a
 * formant-preserving or studio-quality pitch shifter. It adds no low-pass or
 * underwater effect.</p>
 *
 * <p>Each playback stream must own its own instance. Instances are not thread
 * safe: process/reset must be serialized by the owner, and reset on disconnect,
 * mute or stream reassignment. History holds 50 ms plus ring-buffer padding per stream; no I/O or
 * recording is performed.</p>
 */
public final class PcmPitchShifter {
    public static final int SAMPLE_RATE = 48_000;
    public static final double MIN_SEMITONES = -12.0;
    public static final double MAX_SEMITONES = 12.0;

    private final int sweepSamples;
    private static final int MIN_DELAY_SAMPLES = 2;
    private final int historySize;
    private final int historyMask;
    private static final int WINDOW_SIZE = 2_048;
    private static final double[] WINDOW = window();

    private final short[] history;

    public PcmPitchShifter(){this(48000);}
    public PcmPitchShifter(double sampleRate){
        if(!Double.isFinite(sampleRate)||sampleRate<8000||sampleRate>192000)throw new IllegalArgumentException("Unsupported sample rate");
        sweepSamples=(int)Math.round(sampleRate*.05);
        historySize=Integer.highestOneBit(sweepSamples+MIN_DELAY_SAMPLES)*2;historyMask=historySize-1;history=new short[historySize];
    }
    private int writeIndex;
    private double phase;
    private double configuredSemitones = Double.NaN;
    private double phaseStep;
    private boolean hasHistory;

    /**
     * Processes one packet without modifying it. Fractional semitones are
     * supported. Zero bypasses without copying and clears all previous audio.
     * Empty packets do not advance the stream's sample clock.
     *
     * @throws IllegalArgumentException for non-finite or out-of-range pitch
     * @throws NullPointerException for a null packet
     */
    public short[] process(short[] input, double semitones) {
        Objects.requireNonNull(input, "input");
        if (!Double.isFinite(semitones) || semitones < MIN_SEMITONES || semitones > MAX_SEMITONES) {
            throw new IllegalArgumentException("Pitch must be finite and between -12 and 12 semitones");
        }
        if (semitones == 0.0) {
            reset();
            return input;
        }
        if (input.length == 0) return input;
        if (semitones != configuredSemitones) {
            configuredSemitones = semitones;
            phaseStep = (1.0 - Math.pow(2.0, semitones / 12.0)) / sweepSamples;
        }

        hasHistory = true;
        short[] output = new short[input.length];
        for (int i = 0; i < input.length; i++) {
            history[writeIndex] = input[i];
            double otherPhase = phase + 0.5;
            if (otherPhase >= 1.0) otherPhase -= 1.0;
            double weight = weight(phase);
            double sample = read(phase) * weight + read(otherPhase) * (1.0 - weight);
            int rounded = (int) Math.round(sample);
            output[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, rounded));

            writeIndex = (writeIndex + 1) & historyMask;
            phase += phaseStep;
            if (phase >= 1.0) phase -= 1.0;
            else if (phase < 0.0) {
                phase += 1.0;
                // A sub-ulp negative increment can round back to exactly 1.0.
                // Keep table indexing inside [0, 1) for every finite parameter.
                if (phase >= 1.0) phase = 0.0;
            }
        }
        return output;
    }

    /** Erases delayed audio, including when an effect is disabled mid-stream. */
    public void reset() {
        if (hasHistory) Arrays.fill(history, (short) 0);
        hasHistory = false;
        writeIndex = 0;
        phase = 0.0;
        configuredSemitones = Double.NaN;
        phaseStep = 0.0;
    }

    private double read(double readPhase) {
        double position = writeIndex - MIN_DELAY_SAMPLES - readPhase * sweepSamples;
        int lower = (int) Math.floor(position);
        double fraction = position - lower;
        int first = history[lower & historyMask];
        int second = history[(lower + 1) & historyMask];
        return first + (second - first) * fraction;
    }

    private static double weight(double phase) {
        double position = phase * WINDOW_SIZE;
        int lower = (int) position;
        double fraction = position - lower;
        return WINDOW[lower] + (WINDOW[lower + 1] - WINDOW[lower]) * fraction;
    }

    private static double[] window() {
        double[] window = new double[WINDOW_SIZE + 1];
        for (int i = 0; i <= WINDOW_SIZE; i++) {
            window[i] = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / WINDOW_SIZE);
        }
        return window;
    }
}

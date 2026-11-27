/* Reality Framework adaptation, 2026-10-30:
 * Derived from JSyn tree 76ff1df6c93812da79fbaf65bf8c9239d5f9efa8 (Apache-2.0).
 * Package relocated. See META-INF/licenses/JSyn-Apache-2.0.txt and JSyn-NOTICE.txt.
 */
/* Adaptation changes: removed JSyn synthesis ports and scheduling; fixed the original
 * 44100 Hz TODO by scaling delays and modulation; deterministic local PRNG; mono fold.
 * The Dattorro figure-eight tank, allpass coefficients and measured decay mapping remain
 * from Phil Burk's implementation. No upstream audio device or synthesis thread is started.
 */
/*
 * Copyright 2022 Phil Burk
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.reality.common.creator.media.dsp;


/**
 * Simple reverberation effect based on a "figure eight"
 * network of all-pass filters and delays.
 *
 * This reverb  does not have a pre-delay or early reflections.
 * It can be used as the "tail" of a more complex reverb that
 * adds those functions.
 *
 * The algorithm is based on
 * "Effect Design Part 1: Reverberator and Other Filters"
 * by Jon Dattorro, CCRMA, Stanford University 1996
 *
 * Sample rate scaling and deterministic per-stream modulation added by Reality Framework.
 */

public final class JsynPlateReverb {

    private static final double MAX_DECAY = 0.98;
    // These default values are based on table-1 of the paper by Jon Dattorro.
    private static final float DECAY_DIFFUSION_1 = 0.70f;
    private static final float DECAY_DIFFUSION_2 = 0.50f;
    private static final float INPUT_DIFFUSION_1 = 0.75f;
    private static final float INPUT_DIFFUSION_2 = 0.625f;
    private static final float DAMPING = 0.5f;
    private static final float BANDWIDTH = 0.99995f;

    private static class RandomModulator {
        private PseudoRandom randomNum = new PseudoRandom(99887766);
        protected float prevNoise, currNoise;
        private float mPhase;
        private float mPhaseIncrement;

        void setFrequency(float frequency, float sampleRate) {
            mPhaseIncrement = frequency / sampleRate;
        }

        // Generate ramps between random points between -1.0 and +1.0.
        public float generate() {
            mPhase += mPhaseIncrement;

            // calculate new random value whenever phase passes 1.0
            if (mPhase > 1.0) {
                prevNoise = currNoise;
                currNoise = (float) randomNum.nextRandomDouble();
                // reset phase for interpolation
                mPhase -= 1.0;
            }

            // interpolate current
            return prevNoise + (mPhase * (currNoise - prevNoise));
        }
    }

    /**
     * Allpass delay modulated by a random ramp.
     */
    private static class VariableAllPassDelay {
        RandomModulator mModulator = new RandomModulator();
        private float[] mBuffer;
        private int mLength;
        private int mCursor;
        private int mModulationDepth;
        private float mCoefficient = 0.65f;

        VariableAllPassDelay(int length, float coefficient) {
            mLength = length;
            mBuffer = new float[2 * length];
            mCoefficient = coefficient;
            setModulationDepth(40);
        }

        void setModulationDepth(int depthInFrames) {
            mModulationDepth = Math.min(depthInFrames, mLength / 3);
        }

        void setFrequency(float frequency, float sampleRate) {
            mModulator.setFrequency(frequency, sampleRate);
        }

        private float process(float input) {
            int readCursor = mCursor - mLength;
            readCursor += (int)(mModulator.generate() * mModulationDepth);
            if (readCursor < 0) readCursor += mBuffer.length;

            float z = mBuffer[readCursor];

            float x = input - (z * mCoefficient );
            mBuffer[mCursor] = x;
            mCursor++;
            if (mCursor >= mBuffer.length) mCursor = 0;
            return z + (x * mCoefficient);
        }
    }

    // y = x*c + y*(1-c)
    private static class OnePoleLowPassFilter {
        private float mDelay;
        private float mCoefficient;

        OnePoleLowPassFilter(float coefficient) {
            mCoefficient = coefficient;
        }

        private float process(float input) {
            float output = (input * mCoefficient)
                    + (mDelay * (1.0f - mCoefficient));
            mDelay = output;
            return output;
        }

        public void setCoefficient(float coefficient) {
            mCoefficient = coefficient;
        }
    }

    // One side of the figure eight.
    private class ReverbSide {
        VariableAllPassDelay variableDelay;
        OnePoleLowPassFilter mLowPass = new OnePoleLowPassFilter(1.0f - DAMPING);
        SimpleDelay mDelay1;
        AllPassDelay mAllPassDelay;
        SimpleDelay  mDelay2;
        private float outputScaler = 0.6f;
        private float mOutput;

        ReverbSide(int d1, int d2, int d3, int d4) {
            // This all pass reverses the signs.
            variableDelay = new VariableAllPassDelay(d1, 0.0f - DECAY_DIFFUSION_1);
            mDelay1 = new SimpleDelay(d2);
            mAllPassDelay = new AllPassDelay(d3, DECAY_DIFFUSION_2);
            mDelay2 = new SimpleDelay(d4);
        }

        public void setFrequency(float frequency, float sampleRate) {
            variableDelay.setFrequency(frequency, sampleRate);
        }

        private float process(float input) {
            float temp = variableDelay.process(input);
            mOutput = temp;
            temp = mDelay1.process(temp);
            mOutput -= temp;
            temp = mLowPass.process(temp);
            temp *= mDecay;
            temp = mAllPassDelay.process(temp);
            mOutput += temp;
            temp = mDelay2.process(temp);
            temp *= mDecay;
            mOutput -= temp;
            return temp;
        }

        private float getOutput() {
            return mOutput * outputScaler;
        }

        public void setDamping(float damping) {
            mLowPass.setCoefficient(1.0f - damping);
        }
    }

    private float mDecay;
    private float mLeftFeedback;
    private float mRightFeedback;

    private OnePoleLowPassFilter mBandwidthLowPass = new OnePoleLowPassFilter(BANDWIDTH);
    private AllPassDelay mDiffusion1;
    private AllPassDelay mDiffusion2;
    private AllPassDelay mDiffusion3;
    private AllPassDelay mDiffusion4;
    private ReverbSide mLeftSide;
    private ReverbSide mRightSide;


    /**
     * This reverb uses multiple delay lines. The size parameter
     * scales the allocated size. A value of 1.0 is the default.
     * At low values the reverb will sound more metallic, like a comb filter.
     * At larger values it will sound more echoey.
     *
     * All parameters are checked before allocating the delay lines.
     *
     * @param size adjust internal delay sizes
     * @param sampleRate stream sample rate in Hz
     * @param seconds approximate time to decay by 60 dB, using JSyn's measured mapping
     * @param damping feedback damping from 0 (bright) to 1 (dark)
     */
    public JsynPlateReverb(double size, double sampleRate, double seconds, double damping) {
        if (!Double.isFinite(size) || size < .05 || size > 5
                || !Double.isFinite(sampleRate) || sampleRate < 8000 || sampleRate > 192000
                || !Double.isFinite(seconds) || seconds < .01 || seconds > 30
                || !Double.isFinite(damping) || damping < 0 || damping > 1)
            throw new IllegalArgumentException("Invalid plate reverb configuration");
        double delayScale = size * sampleRate / 44100;



        // delay line sizes
        // These are from the original paper.
        // int[] zs = {142, 107, 379, 277, // diffusion
        //     672, 4453, 1800, 3720, // left
        //     908, 4217, 2656, 3163}; // right
        // These are aligned to nearby primes.
        int[] zs = {149, 107, 379, 277, // diffusion
            677, 4453, 1801, 3727, // left
            911, 4217, 2657, 3169}; // right

        mDiffusion1 = new AllPassDelay(Math.max(1, (int)(zs[0] * delayScale)), INPUT_DIFFUSION_1);
        mDiffusion2 = new AllPassDelay(Math.max(1, (int)(zs[1] * delayScale)), INPUT_DIFFUSION_1);
        mDiffusion3 = new AllPassDelay(Math.max(1, (int)(zs[2] * delayScale)), INPUT_DIFFUSION_2);
        mDiffusion4 = new AllPassDelay(Math.max(1, (int)(zs[3] * delayScale)), INPUT_DIFFUSION_2);
        mLeftSide = new ReverbSide(Math.max(1, (int)(zs[4] * delayScale)), Math.max(1, (int)(zs[5] * delayScale)),
                Math.max(1, (int)(zs[6] * delayScale)), Math.max(1, (int)(zs[7] * delayScale)));
        mRightSide = new ReverbSide(Math.max(1, (int)(zs[8] * delayScale)), Math.max(1, (int)(zs[9] * delayScale)),
                Math.max(1, (int)(zs[10] * delayScale)), Math.max(1, (int)(zs[11] * delayScale)));
        mLeftSide.setFrequency(0.7f, (float)sampleRate);
        mRightSide.setFrequency(1.2f, (float)sampleRate);
        mLeftSide.variableDelay.setModulationDepth((int)(40 * sampleRate / 44100));
        mRightSide.variableDelay.setModulationDepth((int)(40 * sampleRate / 44100));
        mDecay = (float)convertTimeToDecay(size, seconds);
        mLeftSide.setDamping((float)damping);
        mRightSide.setDamping((float)damping);
    }

    // Update both sides before folding their outputs to mono in apply().
    private void process(float x) {
        x = mBandwidthLowPass.process(x);
        x = mDiffusion1.process(x);
        x = mDiffusion2.process(x);
        x = mDiffusion3.process(x);
        x = mDiffusion4.process(x);
        // left side of the figure eight uses right side feedback
        float leftSum = x + mRightFeedback;
        mLeftFeedback = mLeftSide.process(leftSum);
        // right side of the figure eight uses left side feedback
        float rightSum = x + mLeftFeedback;
        mRightFeedback = mRightSide.process(rightSum);
    }


    // This equation was derived from measuring the actual RT60 as a function
    // of size and decay.
    // time = size * (0.52 - (4.7 *  Math.log(1.0001 - (decay * decay))));
    // time/size = 0.52 - (4.7 *  Math.log(1.0001 - (decay * decay)))
    // time/size - 0.52 = -4.7 *  Math.log(1.0001 - (decay * decay))
    // (0.52 - (time/size))/ 4.7 = Math.log(1.0001 - (decay * decay))
    // Math.exp((0.52 - (time/size))/ 4.7) = 1.0001 - (decay * decay)
    // 1.001 - Math.exp((0.52 - (time/size))/ 4.7) = decay * decay
    // decay = Math.sqrt(1.001 - Math.exp((0.52 - (time/size))/ 4.7))
    private double convertTimeToDecay(double size, double time) {
        double exponent = (0.52 - (time / size))/ 4.7;
        double square = 1.001 - Math.exp(exponent);
        double decay = Math.sqrt(Math.max(0.0, square)); // avoid sqrt(negative)
        return Math.min(MAX_DECAY, decay);
    }

    /** Process exactly one input frame; no engine thread, ports, queues or device access.
     * Stereo tank is folded to mono for Reality's current media/voice stream contract. */
    public double apply(double sample) {
        process((float)sample);
        return ((double)mLeftSide.getOutput() + mRightSide.getOutput()) * .5;
    }
}

package com.reality.neoforge.compat.voice;

import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoicePitchShifterTest {
    @Test void zeroPitchIsAnAllocationFreeBitExactBypass() {
        var shifter = new VoicePitchShifter();
        short[] input = {Short.MIN_VALUE, -5, 0, 17, Short.MAX_VALUE};
        assertSame(input, shifter.process(input, 0));
        assertSame(input, shifter.process(input, -0.0));
        assertArrayEquals(new short[]{Short.MIN_VALUE, -5, 0, 17, Short.MAX_VALUE}, input);
    }

    @Test void octaveAndFractionalPitchChangeFrequencyWithoutChangingDuration() {
        // 440 Hz has an integer number of periods between the two read heads,
        // letting this check pitch accurately without grain-interference sidebands.
        for (double semitones : new double[]{-12, -7, -0.5, 0.5, 7, 12}) {
            short[] input = tone(440, VoicePitchShifter.SAMPLE_RATE);
            short[] original = input.clone();
            short[] output = new VoicePitchShifter().process(input, semitones);
            assertNotSame(input, output);
            assertEquals(input.length, output.length);
            assertArrayEquals(original, input, "The caller's packet must stay unchanged");
            double expected = 440 * Math.pow(2, semitones / 12);
            assertEquals(expected, measuredFrequency(output, 4_800), 1.0, "semitones=" + semitones);
            assertTrue(rms(output, 4_800) > 5_000, "Shifted signal must not vanish");
        }
    }

    @Test void arbitraryPacketsProduceExactlyTheSameStreamAsOneCall() {
        short[] input = new short[VoicePitchShifter.SAMPLE_RATE * 2];
        Random random = new Random(68710);
        for (int i = 0; i < input.length; i++) input[i] = (short) random.nextInt();
        for (double semitones : new double[]{-12, -3.25, 8.5, 12}) {
            short[] expected = new VoicePitchShifter().process(input, semitones);
            var split = new VoicePitchShifter();
            short[] actual = new short[input.length];
            int offset = 0;
            while (offset < input.length) {
                int length = Math.min(1 + random.nextInt(1_920), input.length - offset);
                short[] packet = Arrays.copyOfRange(input, offset, offset + length);
                short[] processed = split.process(packet, semitones);
                assertEquals(length, processed.length);
                System.arraycopy(processed, 0, actual, offset, length);
                offset += length;
            }
            assertArrayEquals(expected, actual, "Packet boundaries cannot reset DSP phase/history");
        }
    }

    @Test void resetAndZeroBypassEraseAllHistoricalAudio() {
        for (boolean bypass : new boolean[]{false, true}) {
            var shifter = new VoicePitchShifter();
            shifter.process(tone(400, 8_000), 12);
            if (bypass) {
                short[] dry = {42, 43};
                assertSame(dry, shifter.process(dry, 0));
            } else {
                shifter.reset();
            }
            assertArrayEquals(new short[8_000], shifter.process(new short[8_000], -12));
            shifter.reset();
            short[] input = tone(700, 10_000);
            assertArrayEquals(new VoicePitchShifter().process(input, 3), shifter.process(input, 3));
        }
    }

    @Test void silenceAndEmptyPacketsNeverCreateSoundOrAdvanceTime() {
        var shifter = new VoicePitchShifter();
        short[] empty = new short[0];
        assertSame(empty, shifter.process(empty, 12));
        assertArrayEquals(new short[8_000], shifter.process(new short[8_000], 12));
        shifter.reset();
        short[] prefix = tone(300, 251);
        short[] suffix = tone(450, 3_209);
        var reference = new VoicePitchShifter();
        assertArrayEquals(reference.process(prefix, -4), shifter.process(prefix, -4));
        assertSame(empty, shifter.process(empty, 7));
        assertArrayEquals(reference.process(suffix, -4), shifter.process(suffix, -4));
    }

    @Test void streamsAreIndependentAndPitchCanChangeWithoutGrowingAudio() {
        var first = new VoicePitchShifter();
        var second = new VoicePitchShifter();
        short[] loud = new short[960];
        Arrays.fill(loud, Short.MAX_VALUE);
        for (int i = 0; i < 100; i++) {
            double semitones = (i % 25) - 12;
            assertEquals(960, first.process(loud, semitones).length);
            assertArrayEquals(new short[960], second.process(new short[960], semitones));
        }
        first.reset();
        assertArrayEquals(new VoicePitchShifter().process(loud, 8), first.process(loud, 8));
    }

    @Test void constantFullScaleInputDoesNotClipWrapOrLoseDcGain() {
        for (short value : new short[]{Short.MIN_VALUE, Short.MAX_VALUE}) {
            short[] input = new short[12_000];
            Arrays.fill(input, value);
            for (double semitones : new double[]{-12, -0.25, 0.25, 12}) {
                short[] output = new VoicePitchShifter().process(input, semitones);
                for (int i = 2_403; i < output.length; i++) assertEquals(value, output[i]);
            }
        }
    }

    @Test void delayedAudioIsBoundedAndDoesNotAccumulateOverLongerStreams() {
        var shifter = new VoicePitchShifter();
        for (int packet = 0; packet < 500; packet++) {
            assertEquals(960, shifter.process(tone(440, 960), -12).length);
        }
        short[] silence = shifter.process(new short[4_800], -12);
        for (int i = 2_403; i < silence.length; i++) assertEquals(0, silence[i]);
    }

    @Test void invalidParametersAreRejectedWithoutCorruptingExistingStream() {
        var actual = new VoicePitchShifter();
        var expected = new VoicePitchShifter();
        short[] packet = tone(300, 960);
        assertArrayEquals(expected.process(packet, 3), actual.process(packet, 3));
        for (double invalid : new double[]{Double.NaN, Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY, -12.000001, 12.000001}) {
            assertThrows(IllegalArgumentException.class, () -> actual.process(packet, invalid));
            assertThrows(IllegalArgumentException.class, () -> actual.process(new short[0], invalid));
        }
        assertThrows(NullPointerException.class, () -> actual.process(null, 0));
        assertArrayEquals(expected.process(packet, 3), actual.process(packet, 3));
    }

    @Test void tinyFinitePitchDoesNotEscapeWindowBounds() {
        for (double semitones : new double[]{Double.MIN_VALUE, -Double.MIN_VALUE,
                2e-15, -2e-15, 1e-12, -1e-12}) {
            short[] input = tone(440, 4_800);
            assertEquals(input.length, new VoicePitchShifter().process(input, semitones).length);
        }
    }

    private static short[] tone(double hz, int count) {
        short[] samples = new short[count];
        for (int i = 0; i < count; i++) {
            samples[i] = (short) Math.round(12_000 * Math.sin(2 * Math.PI * hz * i / VoicePitchShifter.SAMPLE_RATE));
        }
        return samples;
    }

    private static double measuredFrequency(short[] samples, int start) {
        double firstCrossing = -1;
        double lastCrossing = -1;
        int crossings = 0;
        for (int i = start + 1; i < samples.length; i++) {
            if (samples[i - 1] <= 0 && samples[i] > 0) {
                double crossing = i - 1 + (-samples[i - 1] / (double) (samples[i] - samples[i - 1]));
                if (crossings++ == 0) firstCrossing = crossing;
                lastCrossing = crossing;
            }
        }
        assertTrue(crossings > 10);
        return (crossings - 1) * VoicePitchShifter.SAMPLE_RATE / (lastCrossing - firstCrossing);
    }

    private static double rms(short[] samples, int start) {
        double sum = 0;
        for (int i = start; i < samples.length; i++) sum += (double) samples[i] * samples[i];
        return Math.sqrt(sum / (samples.length - start));
    }
}

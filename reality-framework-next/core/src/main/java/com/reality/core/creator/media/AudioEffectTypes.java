package com.reality.core.creator.media;

import java.util.*;

/** Pure parameter contract shared by all PCM consumers. No platform or audio-device state. */
public final class AudioEffectTypes {
    public record Parameter(double min, double max, double fallback, boolean integer) {}
    public record Spec(int version, Map<String, Parameter> parameters) {
        public Spec { parameters = Map.copyOf(parameters); }
    }
    private static final Map<String, Spec> BASE_SPECS = Map.ofEntries(
            Map.entry("lowpass", new Spec(1, Map.ofEntries(Map.entry("cutoffHz", new Parameter(40d, 20000d, 900d, false))))),
            Map.entry("highpass", new Spec(1, Map.ofEntries(Map.entry("cutoffHz", new Parameter(40d, 20000d, 300d, false))))),
            Map.entry("echo", new Spec(1, Map.ofEntries(Map.entry("delayMs", new Parameter(10d, 1000d, 120d, false)), Map.entry("feedback", new Parameter(0d, 0.85d, 0.25d, false)), Map.entry("mix", new Parameter(0d, 1d, 0.25d, false))))),
            Map.entry("tremolo", new Spec(1, Map.ofEntries(Map.entry("rateHz", new Parameter(0.1d, 20d, 4d, false)), Map.entry("depth", new Parameter(0d, 1d, 0.4d, false))))),
            Map.entry("distortion", new Spec(1, Map.ofEntries(Map.entry("drive", new Parameter(1d, 12d, 2d, false)), Map.entry("mix", new Parameter(0d, 1d, 0.3d, false))))),
            Map.entry("gain_db", new Spec(2, Map.ofEntries(Map.entry("gainDb", new Parameter(-60d, 24d, 0d, false))))),
            Map.entry("lowpass2", new Spec(2, Map.ofEntries(Map.entry("frequencyHz", new Parameter(20d, 20000d, 900d, false)), Map.entry("q", new Parameter(0.1d, 12d, 0.7071067811865476d, false)), Map.entry("stages", new Parameter(1d, 4d, 1d, true))))),
            Map.entry("highpass2", new Spec(2, Map.ofEntries(Map.entry("frequencyHz", new Parameter(20d, 20000d, 120d, false)), Map.entry("q", new Parameter(0.1d, 12d, 0.7071067811865476d, false)), Map.entry("stages", new Parameter(1d, 4d, 1d, true))))),
            Map.entry("peaking_eq", new Spec(2, Map.ofEntries(Map.entry("frequencyHz", new Parameter(20d, 20000d, 1000d, false)), Map.entry("q", new Parameter(0.1d, 12d, 1d, false)), Map.entry("gainDb", new Parameter(-24d, 24d, 0d, false))))),
            Map.entry("low_shelf", new Spec(2, Map.ofEntries(Map.entry("frequencyHz", new Parameter(20d, 20000d, 200d, false)), Map.entry("slope", new Parameter(0.1d, 1d, 1d, false)), Map.entry("gainDb", new Parameter(-24d, 24d, 0d, false))))),
            Map.entry("high_shelf", new Spec(2, Map.ofEntries(Map.entry("frequencyHz", new Parameter(20d, 20000d, 4000d, false)), Map.entry("slope", new Parameter(0.1d, 1d, 1d, false)), Map.entry("gainDb", new Parameter(-24d, 24d, 0d, false))))),
            Map.entry("notch", new Spec(2, Map.ofEntries(Map.entry("frequencyHz", new Parameter(20d, 20000d, 50d, false)), Map.entry("q", new Parameter(0.1d, 30d, 8d, false))))),
            Map.entry("compressor", new Spec(2, Map.ofEntries(Map.entry("thresholdDb", new Parameter(-60d, 0d, -18d, false)), Map.entry("ratio", new Parameter(1d, 20d, 4d, false)), Map.entry("kneeDb", new Parameter(0d, 24d, 6d, false)), Map.entry("attackMs", new Parameter(0.1d, 200d, 10d, false)), Map.entry("releaseMs", new Parameter(10d, 2000d, 120d, false)), Map.entry("makeupDb", new Parameter(-24d, 24d, 0d, false)), Map.entry("mix", new Parameter(0d, 1d, 1d, false))))),
            Map.entry("noise_gate", new Spec(2, Map.ofEntries(Map.entry("thresholdDb", new Parameter(-90d, 0d, -45d, false)), Map.entry("attackMs", new Parameter(0.1d, 100d, 2d, false)), Map.entry("releaseMs", new Parameter(10d, 2000d, 100d, false)), Map.entry("floorDb", new Parameter(-90d, 0d, -80d, false))))),
            Map.entry("limiter", new Spec(2, Map.ofEntries(Map.entry("ceilingDb", new Parameter(-24d, 0d, -1d, false)), Map.entry("releaseMs", new Parameter(1d, 1000d, 60d, false))))),
            Map.entry("chorus", new Spec(2, Map.ofEntries(Map.entry("rateHz", new Parameter(0.05d, 10d, 0.8d, false)), Map.entry("delayMs", new Parameter(12d, 40d, 20d, false)), Map.entry("depthMs", new Parameter(0d, 10d, 4d, false)), Map.entry("feedback", new Parameter(-0.8d, 0.8d, 0.1d, false)), Map.entry("mix", new Parameter(0d, 1d, 0.3d, false))))),
            Map.entry("flanger", new Spec(2, Map.ofEntries(Map.entry("rateHz", new Parameter(0.05d, 10d, 0.4d, false)), Map.entry("delayMs", new Parameter(0.1d, 10d, 1d, false)), Map.entry("depthMs", new Parameter(0d, 5d, 2d, false)), Map.entry("feedback", new Parameter(-0.8d, 0.8d, 0.4d, false)), Map.entry("mix", new Parameter(0d, 1d, 0.4d, false))))),
            Map.entry("reverb", new Spec(2, Map.ofEntries(Map.entry("roomSize", new Parameter(0.1d, 1d, 0.6d, false)), Map.entry("decaySeconds", new Parameter(0.1d, 8d, 1.5d, false)), Map.entry("dampingHz", new Parameter(500d, 18000d, 6000d, false)), Map.entry("preDelayMs", new Parameter(0d, 100d, 15d, false)), Map.entry("mix", new Parameter(0d, 1d, 0.25d, false))))),
            Map.entry("bitcrusher", new Spec(2, Map.ofEntries(Map.entry("bits", new Parameter(2d, 16d, 8d, true)), Map.entry("holdSamples", new Parameter(1d, 32d, 2d, true)), Map.entry("mix", new Parameter(0d, 1d, 0.4d, false))))),
            Map.entry("ringmod", new Spec(2, Map.ofEntries(Map.entry("frequencyHz", new Parameter(10d, 2000d, 60d, false)), Map.entry("mix", new Parameter(0d, 1d, 0.7d, false))))));

    private static final Map<String,Spec> SPECS=extended();
    private static Map<String,Spec> extended(){
        var result=new LinkedHashMap<>(BASE_SPECS);
        result.put("spectral_voice", new Spec(3, Map.ofEntries(Map.entry("pitchSemitones", new Parameter(-12d, 12d, 0d, false)), Map.entry("formantSemitones", new Parameter(-12d, 12d, 0d, false)), Map.entry("preserveFormants", new Parameter(0d, 1d, 1d, true)), Map.entry("smoothingHz", new Parameter(60d, 500d, 160d, false)), Map.entry("mix", new Parameter(0d, 1d, 1d, false)))));
        result.put("spectral_denoise", new Spec(3, Map.ofEntries(Map.entry("noiseFloorDb", new Parameter(-90d, -15d, -50d, false)), Map.entry("reductionDb", new Parameter(0d, 36d, 12d, false)), Map.entry("adaptation", new Parameter(0d, 1d, 0.15d, false)), Map.entry("smoothMs", new Parameter(10d, 500d, 80d, false)), Map.entry("mix", new Parameter(0d, 1d, 1d, false)))));
        result.put("dereverb", new Spec(3, Map.ofEntries(Map.entry("taps", new Parameter(2d, 8d, 4d, true)), Map.entry("delayFrames", new Parameter(1d, 8d, 3d, true)), Map.entry("alpha", new Parameter(0.9d, 0.9999d, 0.999d, false)), Map.entry("strength", new Parameter(0d, 1d, 0.6d, false)))));
        result.put("deesser", new Spec(3, Map.ofEntries(Map.entry("frequencyHz", new Parameter(2000d, 12000d, 5000d, false)), Map.entry("thresholdDb", new Parameter(-60d, 0d, -30d, false)), Map.entry("ratio", new Parameter(1d, 20d, 6d, false)), Map.entry("attackMs", new Parameter(0.1d, 50d, 2d, false)), Map.entry("releaseMs", new Parameter(10d, 300d, 80d, false)), Map.entry("maxReductionDb", new Parameter(0d, 24d, 10d, false)), Map.entry("mix", new Parameter(0d, 1d, 1d, false)))));
        result.put("multiband_compressor", new Spec(3, Map.ofEntries(Map.entry("lowSplitHz", new Parameter(80d, 900d, 250d, false)), Map.entry("highSplitHz", new Parameter(1000d, 10000d, 4000d, false)), Map.entry("lowThresholdDb", new Parameter(-60d, 0d, -18d, false)), Map.entry("midThresholdDb", new Parameter(-60d, 0d, -18d, false)), Map.entry("highThresholdDb", new Parameter(-60d, 0d, -18d, false)), Map.entry("lowRatio", new Parameter(1d, 20d, 3d, false)), Map.entry("midRatio", new Parameter(1d, 20d, 3d, false)), Map.entry("highRatio", new Parameter(1d, 20d, 3d, false)), Map.entry("attackMs", new Parameter(0.1d, 200d, 10d, false)), Map.entry("releaseMs", new Parameter(10d, 2000d, 120d, false)), Map.entry("makeupDb", new Parameter(-24d, 24d, 0d, false)), Map.entry("mix", new Parameter(0d, 1d, 1d, false)))));
        result.put("sidechain_compressor", new Spec(3, Map.ofEntries(Map.entry("detector", new Parameter(0d, 3d, 2d, true)), Map.entry("thresholdDb", new Parameter(-60d, 0d, -24d, false)), Map.entry("ratio", new Parameter(1d, 20d, 6d, false)), Map.entry("attackMs", new Parameter(0.1d, 200d, 5d, false)), Map.entry("releaseMs", new Parameter(10d, 2000d, 250d, false)), Map.entry("kneeDb", new Parameter(0d, 24d, 6d, false)), Map.entry("makeupDb", new Parameter(-24d, 24d, 0d, false)), Map.entry("mix", new Parameter(0d, 1d, 1d, false)))));
        result.put("convolution", new Spec(3, Map.ofEntries(Map.entry("mix", new Parameter(0d, 1d, 0.3d, false)), Map.entry("normalize", new Parameter(0d, 1d, 1d, true)), Map.entry("preDelayMs", new Parameter(0d, 100d, 0d, false)))));
        return Collections.unmodifiableMap(result);
    }

    public static Map<String, Spec> specs() { return SPECS; }
    public static int requiredVersion(String type) { return spec(type).version(); }
    private static Spec spec(String type) {
        Spec spec = type == null ? null : SPECS.get(type);
        if (spec == null) throw new IllegalArgumentException("未知音效：" + type);
        return spec;
    }
    public static Map<String, Double> normalize(String type, Map<String, Double> values) {
        var spec = spec(type);
        if (values == null || !spec.parameters().keySet().containsAll(values.keySet()))
            throw new IllegalArgumentException("音效缺少参数或存在未知参数");
        var normalized = new TreeMap<String, Double>();
        spec.parameters().forEach((key, p) -> {
            Double value = values.containsKey(key) ? values.get(key) : p.fallback();
            if (value == null || !Double.isFinite(value) || value < p.min() || value > p.max()
                    || p.integer() && value != Math.rint(value))
                throw new IllegalArgumentException("音效参数超出范围：" + key);
            normalized.put(key, value == 0 ? 0d : value);
        });
        return Collections.unmodifiableMap(normalized);
    }
    private AudioEffectTypes() {}
}

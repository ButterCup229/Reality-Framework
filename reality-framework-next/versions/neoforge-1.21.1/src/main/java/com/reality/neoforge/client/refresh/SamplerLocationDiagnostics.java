package com.reality.neoforge.client.refresh;

/** Explicit diagnostic/verification runs only; normal performance runs have no counters or extra GL calls. */
public final class SamplerLocationDiagnostics {
    public static final boolean VERIFY = Boolean.getBoolean("reality.verifyShaderSamplerLocations");
    public static final boolean ENABLED = VERIFY || Boolean.getBoolean("reality.renderTuningDiagnostics");
    private static long tables, hits, misses, verified;
    private SamplerLocationDiagnostics() {}
    public static void table() { if (ENABLED) tables++; }
    public static void hit() { if (ENABLED) hits++; }
    public static void miss() { if (ENABLED) misses++; }
    public static void verify(int reused, int actual) {
        if (reused != actual) throw new IllegalStateException("Shader sampler location mismatch: " + reused + " != " + actual);
        verified++;
    }
    public record Counts(long tables, long hits, long misses, long verified) {}
    public static Counts counts() { return new Counts(tables, hits, misses, verified); }
}

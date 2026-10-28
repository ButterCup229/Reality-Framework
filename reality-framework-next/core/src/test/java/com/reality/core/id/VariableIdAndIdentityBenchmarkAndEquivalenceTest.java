package com.reality.core.id;

import com.reality.core.creator.player.PlayerIdentity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("VariableId and PlayerIdentity Benchmark and Equivalence Test")
public class VariableIdAndIdentityBenchmarkAndEquivalenceTest {

    @Test
    @DisplayName("VariableId equivalence: standard valid identifiers and parse")
    void testVariableIdValidEquivalence() {
        VariableId v1 = VariableId.parse("reality:san");
        assertEquals("reality", v1.namespace());
        assertEquals("san", v1.path());
        assertEquals("reality:san", v1.asString());
        assertEquals("reality:san", v1.toString());

        // Default namespace
        VariableId v2 = VariableId.parse("fear");
        assertEquals("reality", v2.namespace());
        assertEquals("fear", v2.path());
        assertEquals("reality:fear", v2.asString());

        // Upper to lower ASCII normalization
        VariableId v3 = VariableId.parse("My_Mod.v1:PLAYER-Health_01");
        assertEquals("my_mod.v1", v3.namespace());
        assertEquals("player-health_01", v3.path());

        // of factory method
        VariableId v4 = VariableId.of("MODID", "SOME_PATH");
        assertEquals("modid", v4.namespace());
        assertEquals("some_path", v4.path());

        // Comparison & equality
        VariableId v5 = new VariableId("modid", "some_path");
        assertEquals(v4, v5);
        assertEquals(v4.hashCode(), v5.hashCode());
        assertEquals(0, v4.compareTo(v5));
        assertTrue(v1.compareTo(v4) > 0);
    }

    @Test
    @DisplayName("VariableId equivalence: illegal characters and exact exception messages")
    void testVariableIdExceptions() {
        assertThrows(NullPointerException.class, () -> VariableId.parse(null));
        assertThrows(NullPointerException.class, () -> new VariableId(null, "path"));
        assertThrows(NullPointerException.class, () -> new VariableId("reality", null));

        IllegalArgumentException ex1 = assertThrows(IllegalArgumentException.class, () -> new VariableId("invalid space", "path"));
        assertEquals("Invalid namespace 'invalid space': must match [a-z0-9_.-]+", ex1.getMessage());

        IllegalArgumentException ex2 = assertThrows(IllegalArgumentException.class, () -> new VariableId("reality", "invalid$char"));
        assertEquals("Invalid path 'invalid$char': must match [a-z0-9_.-]+", ex2.getMessage());

        IllegalArgumentException ex3 = assertThrows(IllegalArgumentException.class, () -> new VariableId("", "path"));
        assertEquals("Invalid namespace '': must match [a-z0-9_.-]+", ex3.getMessage());

        IllegalArgumentException ex4 = assertThrows(IllegalArgumentException.class, () -> new VariableId("reality", ""));
        assertEquals("Invalid path '': must match [a-z0-9_.-]+", ex4.getMessage());
    }

    @Test
    @DisplayName("PlayerIdentity equivalence: 32-hex, 36-uuid, and usernames")
    void testPlayerIdentityNormalizeEquivalence() {
        // Empty and null
        assertEquals("", PlayerIdentity.normalize(null));
        assertEquals("", PlayerIdentity.normalize(""));

        // 32-hex UUID (lowercase and uppercase)
        String hex32Lower = "a1b2c3d4e5f60718293a4b5c6d7e8f90";
        String hex32Upper = hex32Lower.toUpperCase();
        assertEquals("a1b2c3d4-e5f6-0718-293a-4b5c6d7e8f90", PlayerIdentity.normalize(hex32Lower));
        assertEquals("a1b2c3d4-e5f6-0718-293a-4b5c6d7e8f90", PlayerIdentity.normalize(hex32Upper));

        // Standard 36-char UUID (mixed case)
        UUID testUuid = UUID.randomUUID();
        String mixedUuid = testUuid.toString().toUpperCase();
        assertEquals(testUuid.toString().toLowerCase(), PlayerIdentity.normalize(mixedUuid));

        // Valid usernames (1-16 chars)
        assertEquals("Steve", PlayerIdentity.normalize("Steve"));
        assertEquals("Alex_007", PlayerIdentity.normalize("Alex_007"));
        assertEquals("1234567890123456", PlayerIdentity.normalize("1234567890123456"));

        // Invalid usernames or selectors
        IllegalArgumentException ex1 = assertThrows(IllegalArgumentException.class, () -> PlayerIdentity.normalize("12345678901234567"));
        assertTrue(ex1.getMessage().contains("玩家 ID"));

        IllegalArgumentException ex2 = assertThrows(IllegalArgumentException.class, () -> PlayerIdentity.normalize("@a"));
        assertTrue(ex2.getMessage().contains("玩家 ID"));

        IllegalArgumentException ex3 = assertThrows(IllegalArgumentException.class, () -> PlayerIdentity.normalize("player@domain.com"));
        assertTrue(ex3.getMessage().contains("玩家 ID"));
    }

    @Test
    @DisplayName("PlayerIdentity equivalence: matches logic and read prefix")
    void testPlayerIdentityMatchesAndRead() {
        UUID testId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        String name = "TestPlayer";

        // matches selector null or empty
        assertTrue(PlayerIdentity.matches(null, testId, name));
        assertTrue(PlayerIdentity.matches("", testId, name));

        // matches name (case-insensitive)
        assertTrue(PlayerIdentity.matches("testplayer", testId, name));
        assertTrue(PlayerIdentity.matches("TESTPLAYER", testId, name));

        // matches UUID (case-insensitive)
        assertTrue(PlayerIdentity.matches("11111111-2222-3333-4444-555555555555", testId, name));
        assertTrue(PlayerIdentity.matches("11111111-2222-3333-4444-555555555555".toUpperCase(), testId, name));

        // Mismatch
        assertFalse(PlayerIdentity.matches("OtherPlayer", testId, name));
        assertFalse(PlayerIdentity.matches("99999999-9999-9999-9999-999999999999", testId, name));
        assertFalse(PlayerIdentity.matches("testplayer", null, name));

        // read method
        assertEquals(OptionalDouble.empty(), PlayerIdentity.read("wrong_prefix:TestPlayer", testId, name));
        assertEquals(OptionalDouble.empty(), PlayerIdentity.read(PlayerIdentity.INPUT_PREFIX + "TestPlayer", null, name));
        assertEquals(OptionalDouble.of(1.0), PlayerIdentity.read(PlayerIdentity.INPUT_PREFIX + "testplayer", testId, name));
        assertEquals(OptionalDouble.of(0.0), PlayerIdentity.read(PlayerIdentity.INPUT_PREFIX + "UnknownUser", testId, name));
    }

    // Volatile sink to strictly prevent JIT dead code elimination
    private static volatile long SINK = 0;

    /**
     * Exact original baseline implementation of VariableId prior to any optimization.
     * Commit: 7a7e61c834ff47ff6d3928c158edf4d576b536a0.
     * Uses regex VALID_IDENTIFIER without any double-validation or new constructor delegation.
     */
    public record LegacyVariableId(String namespace, String path) implements Comparable<LegacyVariableId> {
        private static final Pattern VALID_IDENTIFIER = Pattern.compile("^[a-z0-9_.-]+$");
        public static final String DEFAULT_NAMESPACE = "reality";

        public LegacyVariableId {
            Objects.requireNonNull(namespace, "namespace must not be null");
            Objects.requireNonNull(path, "path must not be null");

            if (!VALID_IDENTIFIER.matcher(namespace).matches()) {
                throw new IllegalArgumentException("Invalid namespace '" + namespace + "': must match [a-z0-9_.-]+");
            }
            if (!VALID_IDENTIFIER.matcher(path).matches()) {
                throw new IllegalArgumentException("Invalid path '" + path + "': must match [a-z0-9_.-]+");
            }
        }

        public static LegacyVariableId parse(String rawId) {
            Objects.requireNonNull(rawId, "rawId must not be null");
            int colonIdx = rawId.indexOf(':');
            if (colonIdx < 0) {
                return new LegacyVariableId(DEFAULT_NAMESPACE, rawId.toLowerCase(Locale.ROOT));
            }
            String ns = rawId.substring(0, colonIdx).toLowerCase(Locale.ROOT);
            String p = rawId.substring(colonIdx + 1).toLowerCase(Locale.ROOT);
            return new LegacyVariableId(ns, p);
        }

        public String asString() { return namespace + ":" + path; }
        @Override public String toString() { return asString(); }
        @Override public int compareTo(LegacyVariableId o) {
            int cmp = this.namespace.compareTo(o.namespace);
            return cmp != 0 ? cmp : this.path.compareTo(o.path);
        }
    }

    /**
     * Exact original baseline implementation of PlayerIdentity.normalize.
     * Uses three successive String.matches regex invocations.
     */
    private static String legacyNormalize(String value) {
        if (value == null || value.isEmpty()) return "";
        if (value.matches("[0-9a-fA-F]{32}")) {
            value = value.substring(0,8)+"-"+value.substring(8,12)+"-"+value.substring(12,16)+"-"+value.substring(16,20)+"-"+value.substring(20);
        }
        if (value.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            return UUID.fromString(value).toString();
        }
        if (!value.matches("[A-Za-z0-9_]{1,16}")) {
            throw new IllegalArgumentException("玩家 ID 请填写游戏用户名或完整 UUID，不是显示名称、选择器或皮肤网址");
        }
        return value;
    }

    @Test
    @DisplayName("Microbenchmark: Fair, interleaved side-by-side comparison with real legacy source and alternating order")
    void testPerformanceMicrobenchmark() {
        String[] candidateIds = {
            "reality:san",
            "modid:custom_attribute_long_name_metric",
            "environment:darkness_level",
            "health",
            "Sanity_Score"
        };
        String[] candidateIdentities = {
            "Steve",
            "0123456789abcdef0123456789abcdef",
            "11111111-2222-3333-4444-555555555555",
            "BenchmarkHero_99"
        };

        // Warmup JIT compiler thoroughly (30,000 iterations each)
        for (int i = 0; i < 30_000; i++) {
            for (String raw : candidateIds) {
                SINK += LegacyVariableId.parse(raw).hashCode();
                SINK += VariableId.parse(raw).hashCode();
            }
            for (String val : candidateIdentities) {
                SINK += legacyNormalize(val).hashCode();
                SINK += PlayerIdentity.normalize(val).hashCode();
            }
        }

        int rounds = 6;
        int itersPerRound = 100_000;

        double[] varLegacyTimes = new double[rounds];
        double[] varNewTimes = new double[rounds];
        double[] idLegacyTimes = new double[rounds];
        double[] idNewTimes = new double[rounds];

        System.out.println("=== FAIR INTERLEAVED MICROBENCHMARK RESULTS ===");

        for (int r = 0; r < rounds; r++) {
            boolean legacyFirst = (r % 2 == 0);

            // VariableId measurement
            long varLegNs = 0, varNewNs = 0;
            if (legacyFirst) {
                long t0 = System.nanoTime();
                for (int i = 0; i < itersPerRound; i++) {
                    for (String raw : candidateIds) {
                        SINK += LegacyVariableId.parse(raw).hashCode();
                    }
                }
                varLegNs = System.nanoTime() - t0;

                long t1 = System.nanoTime();
                for (int i = 0; i < itersPerRound; i++) {
                    for (String raw : candidateIds) {
                        SINK += VariableId.parse(raw).hashCode();
                    }
                }
                varNewNs = System.nanoTime() - t1;
            } else {
                long t1 = System.nanoTime();
                for (int i = 0; i < itersPerRound; i++) {
                    for (String raw : candidateIds) {
                        SINK += VariableId.parse(raw).hashCode();
                    }
                }
                varNewNs = System.nanoTime() - t1;

                long t0 = System.nanoTime();
                for (int i = 0; i < itersPerRound; i++) {
                    for (String raw : candidateIds) {
                        SINK += LegacyVariableId.parse(raw).hashCode();
                    }
                }
                varLegNs = System.nanoTime() - t0;
            }

            varLegacyTimes[r] = (double) varLegNs / (itersPerRound * candidateIds.length * 1000.0);
            varNewTimes[r] = (double) varNewNs / (itersPerRound * candidateIds.length * 1000.0);

            // PlayerIdentity measurement
            long idLegNs = 0, idNewNs = 0;
            if (legacyFirst) {
                long t0 = System.nanoTime();
                for (int i = 0; i < itersPerRound; i++) {
                    for (String val : candidateIdentities) {
                        SINK += legacyNormalize(val).hashCode();
                    }
                }
                idLegNs = System.nanoTime() - t0;

                long t1 = System.nanoTime();
                for (int i = 0; i < itersPerRound; i++) {
                    for (String val : candidateIdentities) {
                        SINK += PlayerIdentity.normalize(val).hashCode();
                    }
                }
                idNewNs = System.nanoTime() - t1;
            } else {
                long t1 = System.nanoTime();
                for (int i = 0; i < itersPerRound; i++) {
                    for (String val : candidateIdentities) {
                        SINK += PlayerIdentity.normalize(val).hashCode();
                    }
                }
                idNewNs = System.nanoTime() - t1;

                long t0 = System.nanoTime();
                for (int i = 0; i < itersPerRound; i++) {
                    for (String val : candidateIdentities) {
                        SINK += legacyNormalize(val).hashCode();
                    }
                }
                idLegNs = System.nanoTime() - t0;
            }

            idLegacyTimes[r] = (double) idLegNs / (itersPerRound * candidateIdentities.length * 1000.0);
            idNewTimes[r] = (double) idNewNs / (itersPerRound * candidateIdentities.length * 1000.0);

            System.out.printf("Round %d (Order: %s): VariableId legacy=%.4f us, new=%.4f us, speedup=%.2fx | PlayerIdentity legacy=%.4f us, new=%.4f us, speedup=%.2fx%n",
                    r, legacyFirst ? "Legacy->New" : "New->Legacy",
                    varLegacyTimes[r], varNewTimes[r], varLegacyTimes[r] / varNewTimes[r],
                    idLegacyTimes[r], idNewTimes[r], idLegacyTimes[r] / idNewTimes[r]);
        }

        double avgVarLeg = java.util.Arrays.stream(varLegacyTimes).average().orElse(0);
        double avgVarNew = java.util.Arrays.stream(varNewTimes).average().orElse(0);
        double avgIdLeg = java.util.Arrays.stream(idLegacyTimes).average().orElse(0);
        double avgIdNew = java.util.Arrays.stream(idNewTimes).average().orElse(0);

        System.out.printf("AVERAGE: VariableId legacy=%.4f us, new=%.4f us, speedup=%.2fx | PlayerIdentity legacy=%.4f us, new=%.4f us, speedup=%.2fx (SINK=%d)%n",
                avgVarLeg, avgVarNew, avgVarLeg / avgVarNew,
                avgIdLeg, avgIdNew, avgIdLeg / avgIdNew, SINK);

        // Assert that new implementation is strictly positive speedup without claiming ungrounded numbers
        assertTrue(avgVarNew < avgVarLeg, "VariableId new should be faster than baseline legacy regex");
        assertTrue(avgIdNew < avgIdLeg, "PlayerIdentity new should be faster than baseline legacy regex");
    }
}

package com.reality.common.creator.building.storage;

import java.nio.file.*;
import java.util.*;

/** Explicit forked-JVM native probe; never loaded by Minecraft or ordinary tests. */
public final class DirectStorageProbe {
    public static void main(String[] args) throws Exception {
        Path sdk = Path.of(args[0]), directory = Path.of(args[1]);Files.createDirectories(directory);
        byte[] input = new byte[16 * 1024 * 1024];new Random(441718).nextBytes(input);
        Path file = directory.resolve("read-fixture.bin");Files.write(file, input);
        var ranges = new ArrayList<BuildingFileReader.Range>();
        ranges.add(new BuildingFileReader.Range(0, 1));ranges.add(new BuildingFileReader.Range(input.length - 1, 1));
        ranges.add(new BuildingFileReader.Range(37, 999));
        for (int i = 0; i < 58; i++) ranges.add(new BuildingFileReader.Range(i * 100003L, 65536));
        var report = new StringBuilder();
        for (int round = 0; round < 6; round++) {
            // Alternate order; first pair is warmup. Always consume and compare results.
            for (int slot = 0; slot < 2; slot++) {
                boolean nativeRead = (round + slot) % 2 == 0;
                long opened = System.nanoTime();
                try (var reader = nativeRead ? new WindowsDirectStorageReader(file, sdk) : BuildingFileReader.ordinary(file)) {
                    long start = System.nanoTime();var actual = reader.read(ranges);long end = System.nanoTime();
                    for (int i = 0; i < ranges.size(); i++) {
                        var range = ranges.get(i);
                        if (!Arrays.equals(Arrays.copyOfRange(input, (int)range.offset(), (int)range.offset() + range.length()), actual.get(i)))
                            throw new AssertionError(reader.backend() + " read mismatch " + i);
                    }
                    report.append(round).append(',').append(reader.backend()).append(',').append((start-opened)/1e6)
                            .append(',').append((end-start)/1e6).append(',').append(ranges.size()).append('\n');
                }
            }
        }
        try (var reader = new WindowsDirectStorageReader(file, sdk)) {
            try { reader.read(List.of(new BuildingFileReader.Range(input.length, 1)));throw new AssertionError("EOF accepted"); }
            catch (java.io.IOException expected) { }
            Thread.currentThread().interrupt();
            try { reader.read(ranges);throw new AssertionError("Cancellation ignored"); }
            catch (java.io.InterruptedIOException expected) { } finally { Thread.interrupted(); }
        }
        Files.writeString(directory.resolve("timings.csv"), "round,backend,openMs,readMs,ranges\n" + report);
        System.out.println("DIRECTSTORAGE_PROBE_PASS\n" + report);
    }
}

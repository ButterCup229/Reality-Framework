package com.reality.common.creator.building.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import static org.junit.jupiter.api.Assertions.*;

class BuildingFileReaderTest {
    @TempDir Path directory;
    private static final List<BuildingFileReader.Range> BATCH = List.of(
            new BuildingFileReader.Range(5, 3), new BuildingFileReader.Range(1, 2));

    private static final class FakeNative implements BuildingFileReader {
        IOException failure = new IOException("injected native read failure");
        IOException closeFailure;
        int reads, closes;
        Runnable beforeFailure = () -> {};
        public List<byte[]> read(List<Range> ranges) throws IOException {
            reads++;beforeFailure.run();throw failure;
        }
        public String backend() { return "fake-native"; }
        public void close() throws IOException { closes++;if (closeFailure != null) throw closeFailure; }
    }
    private Path file() throws IOException {
        return Files.write(directory.resolve("data.pak"), new byte[]{0, 1, 2, 3, 4, 5, 6, 7});
    }
    @Test void failedNativeBatchIsRetriedCompletelyAndFallbackPersists() throws Exception {
        Path path = file();var nativeReader = new FakeNative();
        // The failed native reader is retired once; no partial batch escapes.
        nativeReader.beforeFailure = () -> assertEquals(0, nativeReader.closes);
        try (var reader = new FailoverBuildingFileReader(path, Files.size(path), nativeReader)) {
            var result = reader.read(BATCH);
            assertEquals(2, result.size());assertArrayEquals(new byte[]{5, 6, 7}, result.get(0));
            assertArrayEquals(new byte[]{1, 2}, result.get(1));assertEquals(1, nativeReader.closes);
            assertEquals("file-channel", reader.backend());
            assertArrayEquals(new byte[]{1, 2}, reader.read(BATCH).get(1));
            assertEquals(1, nativeReader.reads);
        }
        assertEquals(1, nativeReader.closes);
    }
    @Test void invalidBatchIsRejectedBeforeNativeAndDoesNotFallback() throws Exception {
        Path path = file();var nativeReader = new FakeNative();
        try (var reader = new FailoverBuildingFileReader(path, Files.size(path), nativeReader)) {
            assertThrows(IOException.class, () -> reader.read(List.of(new BuildingFileReader.Range(7, 2))));
            assertThrows(IOException.class, () -> reader.read(Collections.nCopies(65, new BuildingFileReader.Range(0, 1))));
            assertEquals(0, nativeReader.reads);assertEquals(0, nativeReader.closes);
            assertEquals("fake-native", reader.backend());
        }
    }
    @Test void cancellationExceptionsNeverFallbackEvenWithoutInterruptFlag() throws Exception {
        Path path = file();
        for (IOException cancellation : List.of(new InterruptedIOException("cancelled"),
                new ClosedByInterruptException(), new IOException("wrapped", new InterruptedIOException()),
                new IOException("wrapped", new CancellationException()))) {
            var nativeReader = new FakeNative();nativeReader.failure = cancellation;
            try (var reader = new FailoverBuildingFileReader(path, Files.size(path), nativeReader)) {
                assertSame(cancellation, assertThrows(IOException.class, () -> reader.read(BATCH)));
                assertEquals("fake-native", reader.backend());assertEquals(1, nativeReader.closes);
                assertThrows(IOException.class, () -> reader.read(BATCH));assertEquals(1, nativeReader.reads);
            }
        }
    }
    @Test void interruptedThreadNeverRetriesAndKeepsItsFlag() throws Exception {
        Path path = file();var nativeReader = new FakeNative();
        nativeReader.beforeFailure = () -> Thread.currentThread().interrupt();
        try (var reader = new FailoverBuildingFileReader(path, Files.size(path), nativeReader)) {
            assertSame(nativeReader.failure, assertThrows(IOException.class, () -> reader.read(BATCH)));
            assertTrue(Thread.currentThread().isInterrupted());assertEquals("fake-native", reader.backend());
            assertEquals(1, nativeReader.closes);
        } finally { Thread.interrupted(); }
    }
    @Test void alreadyInterruptedReadDoesNotCallNative() throws Exception {
        Path path = file();var nativeReader = new FakeNative();
        try (var reader = new FailoverBuildingFileReader(path, Files.size(path), nativeReader)) {
            Thread.currentThread().interrupt();
            assertThrows(InterruptedIOException.class, () -> reader.read(BATCH));
            assertTrue(Thread.currentThread().isInterrupted());assertEquals(0, nativeReader.reads);
        } finally { Thread.interrupted(); }
    }
    @Test void failedShutdownMustNotReopenOrdinaryReader() throws Exception {
        Path path = file();var nativeReader = new FakeNative();nativeReader.closeFailure = new IOException("shutdown failed");
        try (var reader = new FailoverBuildingFileReader(path, Files.size(path), nativeReader)) {
            var failure = assertThrows(IOException.class, () -> reader.read(BATCH));
            assertSame(nativeReader.failure, failure);assertArrayEquals(new Throwable[]{nativeReader.closeFailure}, failure.getSuppressed());
            assertEquals("fake-native", reader.backend());assertEquals(1, nativeReader.closes);
        }
    }
    @Test void fallbackRechecksFileLengthRatherThanReturningPartialBatch() throws Exception {
        Path path = file();var nativeReader = new FakeNative();
        nativeReader.beforeFailure = () -> {
            try { Files.write(path, new byte[]{1, 2}); } catch (IOException e) { throw new UncheckedIOException(e); }
        };
        try (var reader = new FailoverBuildingFileReader(path, 8, nativeReader)) {
            var failure = assertThrows(IOException.class, () -> reader.read(BATCH));
            assertArrayEquals(new Throwable[]{nativeReader.failure}, failure.getSuppressed());
            assertEquals("file-channel", reader.backend());assertEquals(1, nativeReader.reads);
        }
    }

    @Test void adjacentRequestedFramesShareReadsButPreserveOrderOwnershipAndGaps() throws Exception {
        var source=new byte[4096];new Random(7301).nextBytes(source);
        Path path=Files.write(directory.resolve("frames.pak"),source);
        var ranges=List.of(new BuildingFileReader.Range(32,17),new BuildingFileReader.Range(49,23),
                new BuildingFileReader.Range(200,3),new BuildingFileReader.Range(8,5),
                new BuildingFileReader.Range(13,4),new BuildingFileReader.Range(8,5));
        try(var grouped=new FileChannelBuildingReader(path,64);var separate=new FileChannelBuildingReader(path,1)){
            var actual=grouped.read(ranges);var expected=separate.read(ranges);
            for(int i=0;i<ranges.size();i++){
                var range=ranges.get(i);
                assertArrayEquals(Arrays.copyOfRange(source,(int)range.offset(),(int)range.offset()+range.length()),actual.get(i));
                assertArrayEquals(expected.get(i),actual.get(i));
            }
            assertEquals(4,grouped.readCalls());assertEquals(6,separate.readCalls());
            actual.get(3)[0]^=1;assertNotEquals(actual.get(3)[0],actual.get(5)[0],"duplicate requests own independent arrays");
            assertArrayEquals(expected.get(0),grouped.read(ranges).get(0),"prior arrays and mutable channel position do not taint next read");
        }
    }

    @Test void groupedReadsKeepLengthBudgetCancellationAndClosedHandleChecks() throws Exception {
        Path path=file();
        try(var reader=new FileChannelBuildingReader(path,64)){
            assertThrows(IOException.class,()->reader.read(List.of(new BuildingFileReader.Range(0,6),new BuildingFileReader.Range(6,3))));
            assertEquals(0,reader.readCalls());
            Thread.currentThread().interrupt();
            try{assertThrows(InterruptedIOException.class,()->reader.read(List.of(new BuildingFileReader.Range(0,4),new BuildingFileReader.Range(4,4))));}
            finally{assertTrue(Thread.interrupted());}
            assertEquals(0,reader.readCalls());
            assertArrayEquals(new byte[]{4,5,6,7},reader.read(List.of(new BuildingFileReader.Range(0,4),new BuildingFileReader.Range(4,4))).get(1));
            reader.close();assertThrows(IOException.class,()->reader.read(BATCH));
        }
    }
}

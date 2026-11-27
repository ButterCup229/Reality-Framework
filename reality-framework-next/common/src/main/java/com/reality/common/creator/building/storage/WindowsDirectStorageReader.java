package com.reality.common.creator.building.storage;

import com.sun.jna.*;
import com.sun.jna.ptr.PointerByReference;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.locks.LockSupport;

/** Optional Windows x64 DirectStorage 1.3 CPU-memory reader, using Minecraft's JNA.
 * ABI is bounded to the pinned SDK, not guessed for arbitrary DLLs. No D3D device,
 * GPU decompression or world-thread work is involved. One owner uses each queue.
 * Microsoft runtime binaries are deliberately NOT bundled with the MIT mod.
 */
public final class WindowsDirectStorageReader implements BuildingFileReader {
    private static final String FACTORY = "6924ea0c-c3cd-4826-b10a-f64f4ed927c1";
    private static final String QUEUE = "cfdbd83f-9e06-4fda-8ea5-69042137f49b";
    private static final String FILE = "5de95e7b-955a-4868-a73c-243b29f4b8da";
    private static final String STATUS = "82397587-7cd5-453b-a02e-31379bd64656";
    private static final int PENDING = 0x8000000a;
    // Keep the native library strongly reachable until every COM object is closed.
    private final NativeLibrary library, coreLibrary;
    private final long fileSize;
    private final Thread owner = Thread.currentThread();
    private Pointer factory, queue, file, status;
    private boolean closed;

    public WindowsDirectStorageReader(Path path, Path sdkDirectory) throws IOException {
        if (!Platform.isWindows() || Native.POINTER_SIZE != 8 || !System.getProperty("os.arch").equals("amd64"))
            throw new IOException("DirectStorage backend requires Windows x64");
        BuildingFileReader.safe(path);fileSize = Files.size(path);
        Path sdk = sdkDirectory.toAbsolutePath().normalize();
        verify(sdk.resolve("dstorage.dll"), "cae65787f61514bec6f012f44546e68b19e39d8854a9ab52af813370d44b272a");
        verify(sdk.resolve("dstoragecore.dll"), "cf85b19a92a8276f8baca0db9bbcd60735bad50768deb303d310e84d5f4fdd11");
        // DLL-load directory + system/default directories, never the working directory.
        coreLibrary = NativeLibrary.getInstance(sdk.resolve("dstoragecore.dll").toString(),
                Map.of(Library.OPTION_OPEN_FLAGS, 0x1100));
        library = NativeLibrary.getInstance(sdk.resolve("dstorage.dll").toString(),
                Map.of(Library.OPTION_OPEN_FLAGS, 0x1100));
        try {
            var result = new PointerByReference();
            try (var iid = guid(FACTORY)) {
                check(library.getFunction("DStorageGetFactory").invokeInt(new Object[]{iid, result}), "factory");
            }
            factory = result.getValue();
            // DSTORAGE_QUEUE_DESC: uint64 source, uint16 capacity, int8 priority,
            // alignment padding, pointer name, pointer device. sizeof=32 on x64.
            try (var desc = new Memory(32);var iid = guid(QUEUE)) {
                desc.clear();desc.setShort(8, (short)128);
                check(call(factory, 3, desc, iid, result), "queue");queue = result.getValue();
            }
            try (var iid = guid(FILE)) {
                check(call(factory, 4, new WString(path.toAbsolutePath().normalize().toString()), iid, result), "file");
                file = result.getValue();
            }
            try (var iid = guid(STATUS)) {
                check(call(factory, 5, 1, null, iid, result), "status");status = result.getValue();
            }
        } catch (IOException | RuntimeException | Error failure) { close();throw failure; }
    }

    @Override public List<byte[]> read(List<Range> ranges) throws IOException {
        owned();if (closed) throw new IOException("DirectStorage reader closed");
        int bytes = BuildingFileReader.validate(ranges, fileSize);
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Building read cancelled");
        if (ranges.isEmpty()) return List.of();
        // All requests share one bounded allocation. It survives until the status
        // fence, or Queue.Close guarantees no more writes after cancellation/error.
        try (var destination = new Memory(bytes);var request = new Memory(104)) {
            int offset = 0;
            try {
                for (var range : ranges) {
                    request.clear();
                    // Options[16], source union[24], destination union[40], uint32
                    // uncompressed size, padding, cancellation tag[8], name[8].
                    request.setPointer(16, file);request.setLong(24, range.offset());request.setInt(32, range.length());
                    request.setPointer(40, destination.share(offset));request.setInt(48, range.length());
                    invoke(queue, 3, request);offset += range.length();
                }
                invoke(queue, 4, status, 0);invoke(queue, 6);
                long deadline = System.nanoTime() + 30_000_000_000L;
                for (;;) {
                    int result = call(status, 4, 0);
                    if (result != PENDING) { check(result, "read");break; }
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("DirectStorage read cancelled");
                    if (System.nanoTime() >= deadline) throw new IOException("DirectStorage read timed out");
                    LockSupport.parkNanos(100_000);
                }
                var output = new ArrayList<byte[]>(ranges.size());offset = 0;
                for (var range : ranges) { output.add(destination.getByteArray(offset, range.length()));offset += range.length(); }
                return output;
            } catch (IOException | RuntimeException | Error failure) {
                // Never release destination memory while native requests can write it.
                close();throw failure;
            }
        }
    }
    @Override public String backend() { return "directstorage-1.3-cpu-memory"; }
    @Override public void close() {
        owned();if (closed) return;closed = true;
        if (queue != null) invoke(queue, 8); // Close, then Release below.
        release(status);release(queue);
        if (file != null) invoke(file, 3);
        release(file);release(factory);
        status = queue = file = factory = null;
        // JNA caches this library process-wide; closing one reader must not unload
        // DLLs used by other building readers. NativeLibrary owns library lifetime.
    }
    private void owned() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Building reader used by a different IO owner");
    }
    private static void verify(Path path, String expected) throws IOException {
        BuildingFileReader.safe(path);
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var in = Files.newInputStream(path)) { byte[] chunk = new byte[65536];int n;while ((n = in.read(chunk)) >= 0) digest.update(chunk, 0, n); }
            if (!HexFormat.of().formatHex(digest.digest()).equals(expected)) throw new IOException("Unsupported DirectStorage runtime: " + path.getFileName());
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    private static Memory guid(String value) {
        var uuid = UUID.fromString(value);var result = new Memory(16);
        long high = uuid.getMostSignificantBits(), low = uuid.getLeastSignificantBits();
        result.setInt(0, (int)(high >>> 32));result.setShort(4, (short)(high >>> 16));result.setShort(6, (short)high);
        for (int i = 0; i < 8; i++) result.setByte(8 + i, (byte)(low >>> (56 - i * 8)));
        return result;
    }
    private static Object[] arguments(Pointer self, Object... args) {
        Object[] all = new Object[args.length + 1];all[0] = self;System.arraycopy(args, 0, all, 1, args.length);return all;
    }
    private static Function function(Pointer self, int slot) { return Function.getFunction(self.getPointer(0).getPointer(slot * 8L)); }
    private static int call(Pointer self, int slot, Object... args) { return function(self, slot).invokeInt(arguments(self, args)); }
    private static void invoke(Pointer self, int slot, Object... args) { function(self, slot).invokeVoid(arguments(self, args)); }
    private static void release(Pointer pointer) { if (pointer != null) call(pointer, 2); }
    private static void check(int result, String operation) throws IOException {
        if (result < 0) throw new IOException("DirectStorage " + operation + " failed: 0x" + Integer.toHexString(result));
    }
}

package com.reality.common.creator.building.storage;

import java.io.EOFException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/** Single IO-owner reader. Adjacent requested ranges share a scatter read into
 * their final owned arrays: no speculative bytes and no extra combined buffer.
 * The group-size seam permits a real one-read-per-range performance control. */
final class FileChannelBuildingReader implements BuildingFileReader {
    private final FileChannel channel;
    private final int maxGroup;
    private long readCalls;

    FileChannelBuildingReader(Path path, int maxGroup) throws IOException {
        if (maxGroup < 1 || maxGroup > 64) throw new IllegalArgumentException("Invalid read group size");
        this.maxGroup = maxGroup;
        channel = FileChannel.open(path, StandardOpenOption.READ);
    }

    @Override public List<byte[]> read(List<Range> ranges) throws IOException {
        // Check before size(): FileChannel metadata IO can also close the handle
        // when entered with the interrupt flag already set.
        checkInterrupted();
        BuildingFileReader.validate(ranges, channel.size());
        var result = new ArrayList<byte[]>(ranges.size());
        for (int first = 0; first < ranges.size();) {
            checkInterrupted();
            int end = first + 1;
            long nextOffset = ranges.get(first).offset() + ranges.get(first).length();
            while (end < ranges.size() && end - first < maxGroup && ranges.get(end).offset() == nextOffset) {
                nextOffset += ranges.get(end).length();
                end++;
            }
            var buffers = new ByteBuffer[end - first];
            for (int i = first; i < end; i++) {
                byte[] bytes = new byte[ranges.get(i).length()];
                result.add(bytes);
                buffers[i - first] = ByteBuffer.wrap(bytes);
            }
            if (buffers.length == 1) {
                var range = ranges.get(first);
                while (buffers[0].hasRemaining()) {
                    checkInterrupted();readCalls++;
                    checkProgress(channel.read(buffers[0], range.offset() + buffers[0].position()));
                }
            } else {
                // This handle is private to one IO owner; position is never shared
                // with another request, DirectStorage queue or world thread.
                channel.position(ranges.get(first).offset());
                for (int pending = 0; pending < buffers.length;) {
                    checkInterrupted();readCalls++;
                    checkProgress(channel.read(buffers, pending, buffers.length - pending));
                    while (pending < buffers.length && !buffers[pending].hasRemaining()) pending++;
                }
            }
            first = end;
        }
        return result;
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Building read cancelled");
    }
    private static void checkProgress(long count) throws IOException {
        if (count < 0) throw new EOFException("Truncated building pack");
        if (count == 0) throw new IOException("Building read made no progress");
    }
    long readCalls() { return readCalls; }
    @Override public String backend() { return "file-channel"; }
    @Override public void close() throws IOException { channel.close(); }
}

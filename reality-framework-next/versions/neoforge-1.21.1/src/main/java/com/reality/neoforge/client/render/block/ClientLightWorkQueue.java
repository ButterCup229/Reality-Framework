package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.util.ArrayDeque;
import java.util.NoSuchElementException;

/** Client light-engine FIFO with bounded idle retention. Small pages avoid copying
 * a growing multi-megabyte array and producing humongous GC allocations. Consumed
 * pages are reusable within the wave; idle retention remains 1 MiB per queue.
 * Owned by one light engine and its thread, with no world references or shared pool.
 * The vanilla declared field type is LongArrayFIFOQueue, so its deque operations
 * are all overridden; the inherited contiguous storage is never used. */
public final class ClientLightWorkQueue extends LongArrayFIFOQueue {
    private static final ThreadLocal<ClientLightWorkQueue[]> WORKER = ThreadLocal.withInitial(
            ()->new ClientLightWorkQueue[]{new ClientLightWorkQueue(),new ClientLightWorkQueue()});
    /** Each worker runs one private layer at a time. Discard any interrupted predecessor. */
    public static ClientLightWorkQueue[] workerPair(){
        finishWorker();
        return WORKER.get();
    }
    static void finishWorker(){
        var pair=WORKER.get();
        for(var queue:pair){
            if(!queue.isEmpty())queue.clear();
            queue.finishBatch();
        }
    }
    // Four queues (sky/block, increase/decrease) retain at most 4 MiB per client level.
    private static final int RETAINED_LONGS = 131072;
    private static final int PAGE_LONGS=8192;
    private final ArrayDeque<long[]> pages=new ArrayDeque<>(),spares=new ArrayDeque<>();
    private int head,tail,count;
    public ClientLightWorkQueue(){super(1);}

    private long[] page(){var p=spares.pollFirst();return p==null?new long[PAGE_LONGS]:p;}
    @Override public void enqueue(long value){
        if(pages.isEmpty()){pages.add(page());head=tail=0;}
        if(tail==PAGE_LONGS){pages.addLast(page());tail=0;}
        pages.getLast()[tail++]=value;count++;
    }
    @Override public void enqueueFirst(long value){
        if(count==0){if(pages.isEmpty())pages.add(page());head=tail=PAGE_LONGS;}
        if(head==0){pages.addFirst(page());head=PAGE_LONGS;}
        pages.getFirst()[--head]=value;count++;
    }

    @Override public long dequeueLong() {
        if (count==0) throw new NoSuchElementException();
        long value=pages.getFirst()[head++];count--;
        if(head==PAGE_LONGS&&pages.size()>1){spares.addLast(pages.removeFirst());head=0;}
        if(count==0)head=tail=0;
        return value;
    }

    @Override public long dequeueLastLong() {
        if(count==0)throw new NoSuchElementException();
        long value=pages.getLast()[--tail];count--;
        if(tail==0&&pages.size()>1){spares.addLast(pages.removeLast());tail=PAGE_LONGS;}
        if(count==0)head=tail=0;
        return value;
    }
    @Override public long firstLong(){if(count==0)throw new NoSuchElementException();return pages.getFirst()[head];}
    @Override public long lastLong(){if(count==0)throw new NoSuchElementException();return pages.getLast()[tail-1];}
    @Override public int size(){return count;}
    @Override public boolean isEmpty(){return count==0;}
    @Override public void clear(){spares.addAll(pages);pages.clear();head=tail=count=0;}
    @Override public void trim(){spares.clear();}

    /** Call after a propagation pass. Never truncate unfinished work, including exception paths. */
    public void finishBatch() {
        if (!isEmpty()) return;
        head=tail=0;
        while((pages.size()+spares.size())*PAGE_LONGS>RETAINED_LONGS)spares.removeLast();
    }

    /** Inspect intact (position, entry) pairs without changing the native FIFO. */
    int copyMatchingPrefix(long entry, long[] positions) {
        if (count < 2) return 0;
        int copied = 0, remaining = count, start = head;
        boolean position = true;
        long pos = 0;
        for (var page : pages) {
            int end = start + Math.min(remaining, PAGE_LONGS - start);
            remaining -= end - start;
            for (int i = start; i < end; i++) {
                if (position) pos = page[i];
                else {
                    if (page[i] != entry) return copied;
                    positions[copied++] = pos;
                    if (copied == positions.length) return copied;
                }
                position = !position;
            }
            if (remaining == 0) break;
            start = 0;
        }
        return copied;
    }

    int retainedCapacity() { return (pages.size()+spares.size())*PAGE_LONGS; }
}

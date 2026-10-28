package com.reality.common.creator.building.cache;

import java.util.Deque;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.ToIntFunction;

/** Control envelopes only. Does not change body-download budgets, retry ownership or wire format. */
public final class BoundedControlDrain {
    public record Result(int messages,int estimatedBytes) {}
    private BoundedControlDrain() {}
    public static <T> Result drain(Deque<T> queue,int maxMessages,int maxBytes,long maxNanos,
            ToIntFunction<T> size,Consumer<T> send,LongSupplier clock) {
        if(maxMessages<=0||maxBytes<=0||maxNanos<=0)return new Result(0,0);
        long start=clock.getAsLong();int sent=0,bytes=0;
        while(!queue.isEmpty()&&sent<maxMessages) {
            if(sent>0&&clock.getAsLong()-start>=maxNanos)break;
            T next=queue.getFirst();int length=size.applyAsInt(next);
            if(length<0||length>maxBytes-bytes)break;
            // A failed enqueue retains ownership; the caller may retry after recovering.
            send.accept(next);queue.removeFirst();sent++;bytes+=length;
        }
        return new Result(sent,bytes);
    }
}

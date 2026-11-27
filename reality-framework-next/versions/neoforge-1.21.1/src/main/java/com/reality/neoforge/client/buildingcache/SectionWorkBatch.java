package com.reality.neoforge.client.buildingcache;

import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;

/** Groups ready items from one client application pass. A partial group leaves with
 * that pass. Only the owning thread opens/submits groups; workers never touch the level. */
final class SectionWorkBatch<I,R> {
    private static final class Completion { volatile boolean done; }
    static final class Ticket<I,R> {
        private final Completion completion;
        private volatile I input;
        private R result;
        Ticket(Completion completion,I input) { this.completion=completion; this.input=input; }
        boolean ready() { return completion.done; }
        R result() { return ready() ? result : null; }
        void cancel() { input=null; }
    }

    private final int capacity;
    private final Predicate<Runnable> submit;
    private final Function<I,R> compute;
    private final BooleanSupplier current;
    private final Runnable wakeOwner;
    private ArrayList<Ticket<I,R>> pending;
    private Completion completion;
    int jobs, items;

    SectionWorkBatch(int capacity, Predicate<Runnable> submit, Function<I,R> compute,
                     BooleanSupplier current, Runnable wakeOwner) {
        this.capacity=capacity;
        this.submit=submit;
        this.compute=compute;
        this.current=current;
        this.wakeOwner=wakeOwner;
    }

    Ticket<I,R> add(I input) {
        if (pending==null) {
            pending=new ArrayList<>(capacity);
            completion=new Completion();
        }
        var ticket=new Ticket<I,R>(completion,input);
        pending.add(ticket);
        if (pending.size()==capacity) flush();
        return ticket;
    }

    void flush() {
        if (pending==null) return;
        var group=pending;
        var signal=completion;
        pending=null;
        completion=null;
        if (submit.test(() -> {
            try {
                for (var ticket : group) {
                    var input=ticket.input;
                    try {
                        if (input!=null && current.getAsBoolean() && !Thread.currentThread().isInterrupted())
                            ticket.result=compute.apply(input);
                    }
                    catch (RuntimeException failed) { /* A missing result takes the existing native path. */ }
                    finally { ticket.input=null; }
                }
            } finally {
                signal.done=true;
                if (current.getAsBoolean()) wakeOwner.run();
            }
        })) {
            jobs++;
            items+=group.size();
        } else {
            for (var ticket : group) ticket.cancel();
            signal.done=true;
            wakeOwner.run();
        }
    }
}

package com.reality.neoforge.compat.sodium;

import java.util.*;
import java.util.function.Consumer;

/** Bounded ownership transfer from workers to the render thread. Disposer must not throw.
 * Invalidation keeps the slot occupied until completion: rapid edits cannot flood the shared builder.
 * Closing cancels without waiting; late results still belong to this mailbox and are released here.
 */
public final class SodiumPeekMailbox<K,V> implements AutoCloseable {
    public static final class Ticket<K> {
        private final K key;
        private boolean valid = true;
        private Runnable cancel = () -> {};
        private Ticket(K key) { this.key = key; }
        public K key() { return key; }
    }
    public record Delivery<K,V>(Ticket<K> ticket, V value) {}
    private final int limit;
    private final Consumer<V> dispose;
    private final Map<K,Ticket<K>> active = new HashMap<>();
    private final ArrayDeque<Delivery<K,V>> ready = new ArrayDeque<>();
    private boolean closed;
    public SodiumPeekMailbox(int limit, Consumer<V> dispose) {
        if(limit < 1) throw new IllegalArgumentException("Positive mailbox capacity required");
        this.limit=limit; this.dispose=Objects.requireNonNull(dispose);
    }
    public synchronized Ticket<K> reserve(K key) {
        if(closed || active.size()>=limit || active.containsKey(key)) return null;
        var ticket=new Ticket<>(Objects.requireNonNull(key));active.put(key,ticket);return ticket;
    }
    public synchronized void bind(Ticket<K> ticket,Runnable cancel) {
        ticket.cancel=Objects.requireNonNull(cancel);
        if(closed || active.get(ticket.key)!=ticket) cancel.run();
    }
    public synchronized void complete(Ticket<K> ticket,V value) {
        Objects.requireNonNull(value);
        if(closed || active.get(ticket.key)!=ticket) { dispose.accept(value);return; }
        ready.addLast(new Delivery<>(ticket,value));
    }
    public synchronized Delivery<K,V> poll() {
        for(Delivery<K,V> delivery; (delivery=ready.pollFirst())!=null;) {
            var ticket=delivery.ticket();
            if(active.get(ticket.key)==ticket) {
                active.remove(ticket.key);
                if(ticket.valid && !closed)return delivery;
            }
            dispose.accept(delivery.value());
        }
        return null;
    }
    public synchronized void invalidate(K key) { var ticket=active.get(key);if(ticket!=null)ticket.valid=false; }
    public synchronized void invalidateAll() { active.values().forEach(ticket->ticket.valid=false); }
    public synchronized boolean pending(K key) { return active.containsKey(key); }
    public synchronized int size() { return active.size(); }
    @Override public synchronized void close() {
        if(closed)return;closed=true;
        var tickets=List.copyOf(active.values());active.clear();
        try { tickets.forEach(ticket->ticket.cancel.run()); }
        finally { for(Delivery<K,V> delivery; (delivery=ready.pollFirst())!=null;)dispose.accept(delivery.value()); }
    }
}

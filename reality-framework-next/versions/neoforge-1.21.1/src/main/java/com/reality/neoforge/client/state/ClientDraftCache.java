package com.reality.neoforge.client.state;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Publish metadata and rules as one snapshot before notifying editor listeners. */
abstract class ClientDraftCache<R> {
    private record Snapshot<R>(long version, long timestamp, String description, List<R> rules) {}
    private volatile Snapshot<R> snapshot = new Snapshot<>(0, 0, "", List.of());
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public synchronized void setDraft(long baseVersion, long timestamp, String description, Collection<R> rules) {
        List<R> copy = rules == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(rules));
        snapshot = new Snapshot<>(baseVersion, timestamp, description == null ? "" : description, copy);
        for (var listener : listeners) {
            try {
                listener.run();
            } catch (Exception ignored) {
                // One failed panel must not prevent another from receiving the update.
            }
        }
    }

    public long getBaseVersion() { return snapshot.version(); }
    public long getModifiedTimestamp() { return snapshot.timestamp(); }
    public String getDescription() { return snapshot.description(); }
    public List<R> getRules() { return snapshot.rules(); }
    public int size() { return snapshot.rules().size(); }

    public void addListener(Runnable listener) {
        if (listener != null) listeners.add(listener);
    }

    public void removeListener(Runnable listener) { listeners.remove(listener); }
    public void clear() { setDraft(0, 0, "", List.of()); }
}

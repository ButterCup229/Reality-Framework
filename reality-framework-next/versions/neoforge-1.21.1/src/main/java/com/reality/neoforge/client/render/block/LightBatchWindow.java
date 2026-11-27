package com.reality.neoforge.client.render.block;

/** Client-thread batching policy. New changes never move an already pending
 * flush deadline; the native propagation algorithm always runs as a whole. */
final class LightBatchWindow {
    private boolean active, pending;
    private long lastChange, pendingSince;

    void changed(long now) { active = true; lastChange = now; }

    boolean defer(long now, boolean hasWork, long window) {
        if (!hasWork) { pending = false; return false; }
        if (window <= 0 || !active || now - lastChange >= window) {
            pending = false; active = false; return false;
        }
        if (!pending) { pending = true; pendingSince = now; }
        if (now - pendingSince >= window) { pending = false; return false; }
        return true;
    }

    void clear() { active = pending = false; lastChange = pendingSince = 0; }
}

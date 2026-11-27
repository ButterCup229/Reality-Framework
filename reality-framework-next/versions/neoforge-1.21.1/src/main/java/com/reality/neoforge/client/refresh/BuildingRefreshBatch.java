package com.reality.neoforge.client.refresh;

import com.reality.neoforge.network.creator.BuildingRenderBoundary;
import net.minecraft.client.Minecraft;

/**
 * Coalesces incoming building notifications into the progressive refresh queue.
 * BEGIN/END never hold meshes or delay queue draining until a whole scene is ready.
 * State is accessed on the client thread; the wire format remains compatible.
 */
public final class BuildingRefreshBatch {
    private static final State STATE = new State();

    private BuildingRefreshBatch() {}

    public static void boundary(BuildingRenderBoundary message) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().location().equals(message.dimension())) return;
        STATE.boundary(mc.level, message.version(), message.begin());
    }

    public static boolean receivingOnClientThread() {
        var mc = Minecraft.getInstance();
        return mc != null && mc.isSameThread() && STATE.receiving(mc.level);
    }

    /** The last accepted BEGIN remains identifiable after its matching END. */
    public static long version(Object level) {
        return STATE.version(level);
    }

    public static void clear() {
        STATE.clear();
    }

    static final class State {
        private Object world;
        private long version;
        private boolean receiving;

        void boundary(Object currentWorld, long incomingVersion, boolean begin) {
            if (currentWorld == null || incomingVersion <= 0) return;
            if (world != currentWorld) {
                clear();
                world = currentWorld;
            }
            if (begin) {
                if (incomingVersion <= version) return;
                version = incomingVersion;
                receiving = true;
            } else if (incomingVersion == version) {
                receiving = false;
            }
        }

        boolean receiving(Object currentWorld) {
            return currentWorld != null && currentWorld == world && receiving;
        }

        long version(Object currentWorld) {
            return currentWorld != null && currentWorld == world ? version : 0;
        }

        void clear() {
            world = null;
            version = 0;
            receiving = false;
        }
    }
}

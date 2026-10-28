package com.reality.neoforge.client.state;

/**
 * Read-only client mirror of the creator capability granted by the current
 * server connection. It is informational only; every mutation is checked
 * again by the server.
 */
public final class ClientCreatorPermissionState {

    private static final ClientCreatorPermissionState INSTANCE = new ClientCreatorPermissionState();

    private volatile boolean creator;

    private ClientCreatorPermissionState() {
    }

    public static ClientCreatorPermissionState getInstance() {
        return INSTANCE;
    }

    public boolean isCreator() {
        return creator;
    }

    public void setCreator(boolean creator) {
        this.creator = creator;
    }

    public void clear() {
        creator = false;
    }
}

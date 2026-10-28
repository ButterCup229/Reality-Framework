package com.reality.neoforge.client.state;

import com.reality.common.realityitem.*;

/** Client definitions must never mutate the integrated server's authoritative registry. */
public final class ClientRealityItemCache {
    private static final ClientRealityItemCache INSTANCE = new ClientRealityItemCache();
    private final RealityItemRegistry registry = new DefaultRealityItemRegistry();
    private final RealityItemResolver resolver = new RealityItemResolver();
    public static ClientRealityItemCache getInstance() { return INSTANCE; }
    public RealityItemRegistry getRegistry() { return registry; }
    public RealityItemResolver getResolver() { return resolver; }
    public void clear() { registry.resetToDefaultSeeds(); }
}

package com.reality.common.script.javascript;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Immutable event data only; no Player, Level, ItemStack, holder, or Java callbacks. */
public record JavaScriptInvocation(JavaScriptProgram program,
                                  Map<JavaScriptRole, JavaScriptSnapshot> snapshots,
                                  Map<JavaScriptRole, JavaScriptAccess> access,
                                  Set<JavaScriptRole> unavailable) {
    public JavaScriptInvocation(JavaScriptProgram program,Map<JavaScriptRole,JavaScriptSnapshot> snapshots,Map<JavaScriptRole,JavaScriptAccess> access){this(program,snapshots,access,Set.of());}
    public JavaScriptInvocation {
        Objects.requireNonNull(program); snapshots = Map.copyOf(snapshots); access = Map.copyOf(access);unavailable=Set.copyOf(unavailable);
        if(!Set.of(JavaScriptRole.SELF,JavaScriptRole.TARGET).containsAll(unavailable))throw new IllegalArgumentException("UNAVAILABLE_ROLE_REQUIRES_CONFIRMED_PHYSICAL_REMOVAL");
        int bindingCount = 0, valueCount = 0;
        for (var role : JavaScriptRole.values()) {
            var snapshot = snapshots.getOrDefault(role, JavaScriptSnapshot.EMPTY);
            var grants = access.getOrDefault(role, JavaScriptAccess.NONE);
            if(unavailable.contains(role)&&(!snapshot.values().isEmpty()||!snapshot.bindings().isEmpty()))throw new IllegalArgumentException("UNAVAILABLE_ROLE_HAS_LIVE_SNAPSHOT");
            if (!grants.read().containsAll(snapshot.values().keySet())) throw new IllegalArgumentException("UNAUTHORIZED_SNAPSHOT_READ");
            var authorized = new HashSet<>(grants.read()); authorized.addAll(grants.write());
            if (!authorized.containsAll(snapshot.bindings())) throw new IllegalArgumentException("UNAUTHORIZED_BINDING_DISCLOSURE");
            if ((role == JavaScriptRole.WORLD || role == JavaScriptRole.SELF) && !grants.nativeStatuses().isEmpty())
                throw new IllegalArgumentException("NATIVE_STATUS_REQUIRES_PLAYER_ROLE");
            bindingCount += snapshot.bindings().size(); valueCount += snapshot.values().size();
        }
        if (bindingCount > 1024 || valueCount > 1024) throw new IllegalArgumentException("SNAPSHOT_LIMIT");
    }
    public JavaScriptSnapshot snapshot(JavaScriptRole role) { return snapshots.getOrDefault(role, JavaScriptSnapshot.EMPTY); }
    public JavaScriptAccess permissions(JavaScriptRole role) { return access.getOrDefault(role, JavaScriptAccess.NONE); }
}

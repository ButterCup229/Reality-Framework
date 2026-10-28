package com.reality.neoforge.client.state;

import com.reality.neoforge.network.entity.ClientboundEntityProjectionPayload;
import com.reality.neoforge.client.resource.ClientPublishedEntityTextures;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import java.util.*;

/** Entries are explicitly removed on tracking end and bounded across world lifecycles. */
public final class ClientEntityProjectionCache {
    private static final Map<UUID, ClientboundEntityProjectionPayload> VIEWS = new LinkedHashMap<>();
    public static void accept(ClientboundEntityProjectionPayload p) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(p.dimension())) return;
        if (p.removed()) { remove(p.entityId()); return; }
        VIEWS.put(p.entityId(), p);
        ClientEntityBody.accept(p);
        while (VIEWS.size() > 4096) {
            var oldest = VIEWS.keySet().iterator().next();
            VIEWS.remove(oldest);
            ClientPublishedEntityTextures.removeProjection(oldest);
            // Visual residency eviction must not reset the real entity's shared dimensions.
        }
        ClientPublishedEntityTextures.projectionChanged(p.entityId(), p.visualAsset(),p.visible()&&p.visual()!=null?p.visual().layerTextures().values():List.of());
    }
    public static ClientboundEntityProjectionPayload get(Entity entity) {
        var view = VIEWS.get(entity.getUUID());
        return view != null && view.dimension().equals(entity.level().dimension().location()) ? view : null;
    }
    public static void remove(UUID id) {
        VIEWS.remove(id);
        ClientEntityBody.remove(id);
        ClientPublishedEntityTextures.removeProjection(id);
    }
    public static void clear() {
        VIEWS.clear();
        ClientEntityBody.clear();
        ClientPublishedEntityTextures.clearProjections();
    }
}

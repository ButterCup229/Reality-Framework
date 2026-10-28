package com.reality.neoforge.network;

import com.reality.neoforge.network.resource.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResourcePayloadBoundaryTest {
    @Test void invalidManifestCountIsRejectedBeforeAllocation() {
        for (int count : new int[]{-1,1025,Integer.MAX_VALUE}) {
            var buf = new FriendlyByteBuf(Unpooled.buffer());
            try { buf.writeLong(1); buf.writeVarInt(count); assertThrows(IllegalArgumentException.class,() -> ClientboundResourceManifestPayload.read(buf)); }
            finally { buf.release(); }
        }
    }
    @Test void invalidRequestCountIsRejectedBeforeAllocation() {
        for (int count : new int[]{-1,17,Integer.MAX_VALUE}) {
            var buf = new FriendlyByteBuf(Unpooled.buffer());
            try { buf.writeVarInt(count); assertThrows(IllegalArgumentException.class,() -> ServerboundRequestResourcePayload.read(buf)); }
            finally { buf.release(); }
        }
    }
    @Test void clientRegistryChangesNeverTouchIntegratedServerRegistry() {
        var server = com.reality.neoforge.item.reality.NeoForgeRealityItemService.getInstance().getRegistry();
        var client = com.reality.neoforge.client.state.ClientRealityItemCache.getInstance();
        var id = com.reality.core.realityitem.RealityItemId.parse("qa:client_only");
        client.getRegistry().register(com.reality.core.realityitem.RealityItemDefinition.builder(id,com.reality.core.rule.model.TargetKey.parse("minecraft:stone")).build());
        try { assertTrue(client.getRegistry().has(id)); assertFalse(server.has(id)); }
        finally { client.clear(); }
    }
}

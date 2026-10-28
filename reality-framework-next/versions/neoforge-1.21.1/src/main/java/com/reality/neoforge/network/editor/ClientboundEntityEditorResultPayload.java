package com.reality.neoforge.network.editor;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientEntityEditorReplies;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

public record ClientboundEntityEditorResultPayload(UUID requestId, boolean success, long version, String message)
        implements CustomPacketPayload {
    public static final Type<ClientboundEntityEditorResultPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "entity_editor_result"));
    public static final StreamCodec<FriendlyByteBuf, ClientboundEntityEditorResultPayload> STREAM_CODEC = StreamCodec.of(
            (b, p) -> { b.writeUUID(p.requestId); b.writeBoolean(p.success); b.writeVarLong(p.version); b.writeUtf(p.message, 1024); },
            b -> new ClientboundEntityEditorResultPayload(b.readUUID(), b.readBoolean(), b.readVarLong(), b.readUtf(1024)));
    public static void handle(ClientboundEntityEditorResultPayload p, IPayloadContext context) {
        context.enqueueWork(() -> ClientEntityEditorReplies.put(p));
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}

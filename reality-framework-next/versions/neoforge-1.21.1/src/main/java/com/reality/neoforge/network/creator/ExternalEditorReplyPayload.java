package com.reality.neoforge.network.creator;

import com.reality.common.creator.editor.EditorTransfer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

public record ExternalEditorReplyPayload(UUID id, boolean success, int part, int total, byte[] body) implements CustomPacketPayload {
    public ExternalEditorReplyPayload { EditorTransfer.check(part,total,body); body=body.clone(); }
    public static final Type<ExternalEditorReplyPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("reality","external_editor_reply"));
    public static final StreamCodec<FriendlyByteBuf,ExternalEditorReplyPayload> STREAM_CODEC = StreamCodec.of(
        (b,p)->{b.writeUUID(p.id);b.writeBoolean(p.success);b.writeVarInt(p.part);b.writeVarInt(p.total);b.writeByteArray(p.body);},
        b->new ExternalEditorReplyPayload(b.readUUID(),b.readBoolean(),b.readVarInt(),b.readVarInt(),b.readByteArray(EditorTransfer.CHUNK_BYTES)));
    public static void handle(ExternalEditorReplyPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(()->com.reality.neoforge.client.editor.ExternalEditorClient.receive(p));
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}

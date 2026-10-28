package com.reality.neoforge.network.creator;

import com.reality.common.creator.editor.EditorTransfer;
import com.reality.neoforge.creator.editor.ExternalEditorService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

public record ExternalEditorRequestPayload(UUID id, Action action, long revision, int part, int total, byte[] body) implements CustomPacketPayload {
    public enum Action { READ_DRAFT, SAVE_DRAFT, LIST_RULES, SET_RULE_ENABLED, GIVE_CONTENT, LIVE_VARIABLES, PUBLISH_CONTENT, INSTANCE_CONTENT, READ_DIAGNOSTICS, ABANDON_WAIT, DRAFT_BACKUPS, MEDIA_UPLOAD }
    public ExternalEditorRequestPayload { EditorTransfer.check(part,total,body); body=body.clone(); }
    public static final Type<ExternalEditorRequestPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("reality","external_editor_request"));
    public static final StreamCodec<FriendlyByteBuf,ExternalEditorRequestPayload> STREAM_CODEC = StreamCodec.of(
        (b,p)->{b.writeUUID(p.id);b.writeEnum(p.action);b.writeVarLong(p.revision);b.writeVarInt(p.part);b.writeVarInt(p.total);b.writeByteArray(p.body);},
        b->new ExternalEditorRequestPayload(b.readUUID(),b.readEnum(Action.class),b.readVarLong(),b.readVarInt(),b.readVarInt(),b.readByteArray(EditorTransfer.CHUNK_BYTES)));
    public static void handle(ExternalEditorRequestPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(()->{if(ctx.player() instanceof ServerPlayer player)ExternalEditorService.handle(player,p);});
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}

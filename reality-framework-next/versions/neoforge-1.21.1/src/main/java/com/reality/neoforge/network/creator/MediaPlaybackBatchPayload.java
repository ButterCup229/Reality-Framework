package com.reality.neoforge.network.creator;

import com.reality.core.creator.media.CanvasMediaAction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** One committed effect batch arrives atomically; fast audio cannot race a later picture packet. */
public record MediaPlaybackBatchPayload(UUID id,String source,List<CanvasMediaAction> actions) implements CustomPacketPayload {
    public static final Type<MediaPlaybackBatchPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","media_batch"));
    public MediaPlaybackBatchPayload {
        Objects.requireNonNull(id);actions=List.copyOf(actions);
        if(source==null||source.length()>100||actions.isEmpty()||actions.size()>32||actions.stream().anyMatch(a->a.voice()!=null))throw new IllegalArgumentException("Invalid media batch");
    }
    public static final StreamCodec<FriendlyByteBuf,MediaPlaybackBatchPayload> CODEC=StreamCodec.of((b,p)->{
        b.writeUUID(p.id());b.writeUtf(p.source(),100);b.writeVarInt(p.actions().size());for(var action:p.actions())b.writeUtf(com.reality.common.creator.schema.CreatorJson.JSON.toJson(action),2048);
    },b->{
        UUID id=b.readUUID();String source=b.readUtf(100);int count=b.readVarInt();if(count<1||count>32)throw new IllegalArgumentException("Invalid media batch count");
        var actions=new ArrayList<CanvasMediaAction>(count);for(int i=0;i<count;i++)actions.add(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(b.readUtf(2048),CanvasMediaAction.class));return new MediaPlaybackBatchPayload(id,source,actions);
    });
    public static void handle(MediaPlaybackBatchPayload p,IPayloadContext context){context.enqueueWork(()->com.reality.neoforge.client.media.ClientMediaPlayback.acceptBatch(p));}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}

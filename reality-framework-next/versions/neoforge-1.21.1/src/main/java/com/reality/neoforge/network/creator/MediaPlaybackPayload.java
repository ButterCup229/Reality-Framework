package com.reality.neoforge.network.creator;

import com.reality.core.creator.media.CanvasMediaAction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

public record MediaPlaybackPayload(UUID id,String source,String operation,CanvasMediaAction action) implements CustomPacketPayload {
    public static final Type<MediaPlaybackPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","media_playback"));
    public MediaPlaybackPayload{Objects.requireNonNull(id);if(source==null||source.length()>100||!Set.of("play","stop_source","stop_all").contains(operation)||operation.equals("play")!=(action!=null))throw new IllegalArgumentException("Invalid media command");}
    public static final StreamCodec<FriendlyByteBuf,MediaPlaybackPayload> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.id);b.writeUtf(p.source,100);b.writeUtf(p.operation,20);b.writeUtf(p.action==null?"":com.reality.common.creator.schema.CreatorJson.JSON.toJson(p.action),2048);},b->{var id=b.readUUID();var source=b.readUtf(100);var op=b.readUtf(20);var data=b.readUtf(2048);return new MediaPlaybackPayload(id,source,op,data.isEmpty()?null:com.reality.common.creator.schema.CreatorJson.JSON.fromJson(data,CanvasMediaAction.class));});
    public static void handle(MediaPlaybackPayload p,IPayloadContext context){context.enqueueWork(()->com.reality.neoforge.client.media.ClientMediaPlayback.accept(p));}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}

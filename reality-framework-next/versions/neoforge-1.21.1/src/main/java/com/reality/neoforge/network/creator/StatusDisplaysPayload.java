package com.reality.neoforge.network.creator;

import com.reality.core.creator.effect.CanvasStatusDisplay;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.List;

public record StatusDisplaysPayload(String dimension,List<CanvasStatusDisplay> entries,int omitted) implements CustomPacketPayload {
    public StatusDisplaysPayload {ResourceLocation.parse(dimension);if(dimension.length()>160||omitted<0)throw new IllegalArgumentException("状态展示快照无效");entries=CanvasStatusDisplay.validate(entries);}
    public static final Type<StatusDisplaysPayload> TYPE=new Type<>(ResourceLocation.parse("reality:status_displays"));
    public static final StreamCodec<FriendlyByteBuf,StatusDisplaysPayload> CODEC=StreamCodec.of((b,p)->b.writeUtf(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),262_144),b->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(b.readUtf(262_144),StatusDisplaysPayload.class));
    public static void handle(StatusDisplaysPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.state.ClientStatusDisplays.accept(p));}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}

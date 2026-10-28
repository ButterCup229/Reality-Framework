package com.reality.neoforge.network.creator;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;
public record BookSavedPayload(UUID token,boolean ok,String message) implements CustomPacketPayload {
    public static final Type<BookSavedPayload> TYPE=new Type<>(ResourceLocation.parse("reality:book_saved"));
    public static final StreamCodec<FriendlyByteBuf,BookSavedPayload> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.token);b.writeBoolean(p.ok);b.writeUtf(p.message,512);},b->new BookSavedPayload(b.readUUID(),b.readBoolean(),b.readUtf(512)));
    public static void handle(BookSavedPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.ui.BlueprintBookScreen.saved(p));}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}

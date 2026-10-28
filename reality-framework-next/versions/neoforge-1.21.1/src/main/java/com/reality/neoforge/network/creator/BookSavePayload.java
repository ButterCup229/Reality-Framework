package com.reality.neoforge.network.creator;
import com.reality.core.creator.content.BookContent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;
public record BookSavePayload(UUID token,List<String> pages) implements CustomPacketPayload {
    public BookSavePayload{pages=new BookContent(pages,true).pages();}
    public static final Type<BookSavePayload> TYPE=new Type<>(ResourceLocation.parse("reality:book_save"));
    public static final StreamCodec<FriendlyByteBuf,BookSavePayload> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.token);BookOpenPayload.writePages(b,p.pages);},b->new BookSavePayload(b.readUUID(),BookOpenPayload.readPages(b)));
    public static void handle(BookSavePayload p,IPayloadContext c){c.enqueueWork(()->{if(c.player() instanceof ServerPlayer player)com.reality.neoforge.item.blueprint.BlueprintBooks.save(player,p.token,p.pages);});}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}

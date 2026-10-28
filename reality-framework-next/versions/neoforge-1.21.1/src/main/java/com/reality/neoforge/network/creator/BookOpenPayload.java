package com.reality.neoforge.network.creator;
import com.reality.core.creator.content.BookContent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;
public record BookOpenPayload(UUID token,String title,BookContent content) implements CustomPacketPayload {
    public static final Type<BookOpenPayload> TYPE=new Type<>(ResourceLocation.parse("reality:book_open"));
    public static final StreamCodec<FriendlyByteBuf,BookOpenPayload> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.token);b.writeUtf(p.title,128);b.writeBoolean(p.content.editable());writePages(b,p.content.pages());},b->{var token=b.readUUID();var title=b.readUtf(128);boolean editable=b.readBoolean();return new BookOpenPayload(token,title,new BookContent(readPages(b),editable));});
    static void writePages(FriendlyByteBuf b,List<String> pages){new BookContent(pages,false);b.writeVarInt(pages.size());pages.forEach(p->b.writeUtf(p,BookContent.MAX_PAGE_LENGTH));}
    static List<String> readPages(FriendlyByteBuf b){int count=b.readVarInt();if(count<1||count>BookContent.MAX_PAGES)throw new IllegalArgumentException("无效书籍页数");var pages=new ArrayList<String>();for(int i=0;i<count;i++)pages.add(b.readUtf(BookContent.MAX_PAGE_LENGTH));return pages;}
    public static void handle(BookOpenPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.ui.BlueprintBookScreen.open(p));}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}

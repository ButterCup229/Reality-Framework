package com.reality.neoforge.network;

import com.reality.neoforge.network.creator.ItemAreaViewPayload;
import com.reality.neoforge.network.creator.ItemAreaViewReply;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ItemAreaViewPayloadTest {
    @Test void offeredSourcesAndReplyRoundTrip(){
        UUID id=UUID.randomUUID();var message=new ItemAreaViewPayload(ResourceLocation.parse("minecraft:overworld"),42,List.of(new ItemAreaViewPayload.Point(id,-.5,64,2)));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{ItemAreaViewPayload.CODEC.encode(buffer,message);assertEquals(message,ItemAreaViewPayload.CODEC.decode(buffer));
            var reply=new ItemAreaViewReply(42,List.of(id));ItemAreaViewReply.CODEC.encode(buffer,reply);assertEquals(reply,ItemAreaViewReply.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());
        }finally{buffer.release();}
    }
    @Test void malformedOrOversizedRepliesAreRejectedBeforeAllocation(){
        UUID id=UUID.randomUUID();assertThrowsExactly(IllegalArgumentException.class,()->new ItemAreaViewReply(1,List.of(id,id)));
        assertThrowsExactly(IllegalArgumentException.class,()->new ItemAreaViewPayload.Point(id,Double.NaN,0,0));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{buffer.writeVarLong(1);buffer.writeVarInt(Integer.MAX_VALUE);assertThrowsExactly(IllegalArgumentException.class,()->ItemAreaViewReply.CODEC.decode(buffer));}finally{buffer.release();}
    }
}

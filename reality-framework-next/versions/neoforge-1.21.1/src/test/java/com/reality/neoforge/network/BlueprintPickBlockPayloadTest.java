package com.reality.neoforge.network;

import com.reality.neoforge.network.creator.BlueprintPickBlockPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BlueprintPickBlockPayloadTest {
    @Test void targetOnlyRoundTrip(){
        var payload=new BlueprintPickBlockPayload(new BlockPos(-1234,120,5678));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            BlueprintPickBlockPayload.CODEC.encode(buffer,payload);
            assertEquals(8,buffer.readableBytes(),"request contains only a target, never client-created item data");
            assertEquals(payload,BlueprintPickBlockPayload.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());
        }finally{buffer.release();}
    }
    @Test void positionIsImmutable(){
        var position=new BlockPos.MutableBlockPos(1,2,3);var payload=new BlueprintPickBlockPayload(position);
        position.set(4,5,6);assertEquals(new BlockPos(1,2,3),payload.pos());
    }
}

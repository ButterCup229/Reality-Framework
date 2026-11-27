package com.reality.neoforge.network;

import com.reality.neoforge.network.creator.BuildingAirBatchPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingAirBatchPayloadTest {
    private static final UUID SESSION=UUID.randomUUID();
    private static final ResourceLocation DIM=ResourceLocation.parse("minecraft:overworld");
    private static BuildingAirBatchPayload message(List<BuildingAirBatchPayload.Entry> entries,byte[] data){
        return new BuildingAirBatchPayload(SESSION,"a".repeat(64),DIM,"b".repeat(64),"owner",entries,data);
    }
    @Test void wirePreservesEachRecoveryIdentityAndOwnsInputMemory(){
        var entries=new ArrayList<BuildingAirBatchPayload.Entry>();for(int i=0;i<64;i++)entries.add(new BuildingAirBatchPayload.Entry(i*3L+1,Long.MIN_VALUE+i));
        byte[] data={4,2,0};var p=message(entries,data);entries.clear();data[0]=9;p.data()[1]=9;
        var b=new FriendlyByteBuf(Unpooled.buffer());try{
            BuildingAirBatchPayload.CODEC.encode(b,p);var decoded=BuildingAirBatchPayload.CODEC.decode(b);
            assertEquals(SESSION,decoded.session());assertEquals(DIM,decoded.dimension());assertEquals(p.entries(),decoded.entries());
            assertEquals(p.owner(),decoded.owner());assertEquals(p.hash(),decoded.hash());assertArrayEquals(new byte[]{4,2,0},decoded.data());assertEquals(0,b.readableBytes());
        }finally{b.release();}
    }
    @Test void sharedBudgetCoversActualUnicodeWireWithoutChargingSixtyFourHeaders(){
        var entries=new ArrayList<BuildingAirBatchPayload.Entry>();for(int i=0;i<64;i++)entries.add(new BuildingAirBatchPayload.Entry(i+1,Long.MIN_VALUE+i));
        String owner="建筑🌌".repeat(30);byte[] body=new byte[512];
        var p=new BuildingAirBatchPayload(SESSION,"a".repeat(64),DIM,"b".repeat(64),owner,entries,body);
        var b=new FriendlyByteBuf(Unpooled.buffer());try{
            BuildingAirBatchPayload.CODEC.encode(b,p);
            int first=BuildingAirBatchPayload.firstEntryBudgetBytes(DIM,owner,body.length),charged=first+63*16;
            assertTrue(charged>=b.readableBytes(),"rate accounting must cover the actual serialized payload");
            assertTrue(charged<first*64/8,"shared header/content is not charged once per section");
        }finally{b.release();}
    }
    @Test void rejectsOversizedEmptyAndUnorderedWork(){
        assertThrowsExactly(IllegalArgumentException.class,()->message(List.of(),new byte[0]));
        for(int count:new int[]{2,65}){
            var entries=new ArrayList<BuildingAirBatchPayload.Entry>();for(int i=0;i<count;i++)entries.add(new BuildingAirBatchPayload.Entry(count==2?1:i+1,0));
            assertThrowsExactly(IllegalArgumentException.class,()->message(entries,new byte[0]));
        }
        var b=new FriendlyByteBuf(Unpooled.buffer());try{
            b.writeUUID(SESSION);b.writeUtf("a".repeat(64));b.writeResourceLocation(DIM);b.writeUtf("b".repeat(64));b.writeUtf("");b.writeVarInt(Integer.MAX_VALUE);
            assertThrowsExactly(IllegalArgumentException.class,()->BuildingAirBatchPayload.CODEC.decode(b));
        }finally{b.release();}
    }
}

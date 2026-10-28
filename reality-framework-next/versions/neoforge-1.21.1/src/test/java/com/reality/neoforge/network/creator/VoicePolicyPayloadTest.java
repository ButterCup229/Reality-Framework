package com.reality.neoforge.network.creator;

import com.reality.neoforge.compat.voice.ClientVoiceState;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoicePolicyPayloadTest {
    @Test void newPolicyCodecRoundTripsAllFields(){
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            var packet=new VoicePolicyPayload(new ClientVoiceState.State(false,true,.5,2,-7.5,12));
            VoicePolicyPayload.CODEC.encode(buffer,packet);assertEquals(34,buffer.readableBytes());
            assertEquals(packet,VoicePolicyPayload.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());
        }finally{buffer.release();}
    }
    @Test void invalidPitchCannotReachClientState(){
        for(double value:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-12.01,12.01}){
            var buffer=new FriendlyByteBuf(Unpooled.buffer());
            try{
                buffer.writeBoolean(true).writeBoolean(true).writeDouble(1).writeDouble(1).writeDouble(value).writeDouble(0);
                assertThrows(IllegalArgumentException.class,()->VoicePolicyPayload.CODEC.decode(buffer));
            }finally{buffer.release();}
        }
    }
}

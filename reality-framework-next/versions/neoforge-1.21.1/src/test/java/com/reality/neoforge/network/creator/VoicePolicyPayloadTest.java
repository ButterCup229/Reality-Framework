package com.reality.neoforge.network.creator;

import com.reality.neoforge.compat.voice.ClientVoiceState;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoicePolicyPayloadTest {
    @Test void advancedPolicyPreservesLargeImpulseAndAutomation(){
        byte[] ir=new byte[65536];new java.util.Random(81).nextBytes(ir);
        var impulse=new com.reality.core.creator.media.AudioImpulse(22050,java.util.Base64.getEncoder().encodeToString(ir));
        var convolution=new com.reality.core.creator.media.AudioEffectChain.Effect("convolution",java.util.Map.of(),impulse,java.util.Map.of());
        var gain=new com.reality.core.creator.media.AudioEffectChain.Effect("gain_db",java.util.Map.of(),null,java.util.Map.of("gainDb",java.util.List.of(new com.reality.core.creator.media.AudioAutomation.Point(0,-12),new com.reality.core.creator.media.AudioAutomation.Point(1,0))));
        var chain=new com.reality.core.creator.media.AudioEffectChain(3,java.util.List.of(convolution,gain));
        var packet=new VoicePolicyPayload(new ClientVoiceState.State(true,true,1,1,0,0,chain,chain));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{VoicePolicyPayload.CODEC.encode(buffer,packet);assertTrue(buffer.readableBytes()>160000);assertEquals(packet,VoicePolicyPayload.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());}
        finally{buffer.release();}
    }
    @Test void extendedPolicyPreservesSixteenFullPrecisionStages(){
        var effect=new com.reality.core.creator.media.AudioEffectChain.Effect("compressor",java.util.Map.of("thresholdDb",-21.12345678912345,"ratio",3.123456789123456,"kneeDb",5.123456789123456,"attackMs",13.12345678912345,"releaseMs",150.1234567891234,"makeupDb",1.123456789123456,"mix",.987654321987654));
        var chain=new com.reality.core.creator.media.AudioEffectChain(2,java.util.Collections.nCopies(16,effect));
        var packet=new VoicePolicyPayload(new ClientVoiceState.State(true,true,1,1,0,0,chain,chain));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{VoicePolicyPayload.CODEC.encode(buffer,packet);assertEquals(packet,VoicePolicyPayload.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());}
        finally{buffer.release();}
    }
    @Test void newPolicyCodecRoundTripsAllFields(){
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            var packet=new VoicePolicyPayload(new ClientVoiceState.State(false,true,.5,2,-7.5,12));
            VoicePolicyPayload.CODEC.encode(buffer,packet);assertEquals(36,buffer.readableBytes());
            assertEquals(packet,VoicePolicyPayload.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());
        }finally{buffer.release();}
    }
    @Test void invalidPitchCannotReachClientState(){
        for(double value:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-12.01,12.01}){
            var buffer=new FriendlyByteBuf(Unpooled.buffer());
            try{
                buffer.writeBoolean(true).writeBoolean(true).writeDouble(1).writeDouble(1).writeDouble(value).writeDouble(0).writeBoolean(false).writeBoolean(false);
                assertThrows(IllegalArgumentException.class,()->VoicePolicyPayload.CODEC.decode(buffer));
            }finally{buffer.release();}
        }
    }
    @Test void effectChainsSurvivePolicyTransportAndMalformedJsonIsRejected(){
        var chain=new com.reality.core.creator.media.AudioEffectChain(1,java.util.List.of(new com.reality.core.creator.media.AudioEffectChain.Effect("echo",java.util.Map.of("mix",.7))));
        var packet=new VoicePolicyPayload(new ClientVoiceState.State(true,true,1,1,0,0,chain,com.reality.core.creator.media.AudioEffectChain.EMPTY));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{VoicePolicyPayload.CODEC.encode(buffer,packet);assertEquals(packet,VoicePolicyPayload.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());}
        finally{buffer.release();}
        var invalid=new FriendlyByteBuf(Unpooled.buffer());
        try{invalid.writeBoolean(true).writeBoolean(true).writeDouble(1).writeDouble(1).writeDouble(0).writeDouble(0).writeBoolean(true).writeUtf("{\"version\":1,\"effects\":[],\"unknown\":1}");assertThrows(RuntimeException.class,()->VoicePolicyPayload.CODEC.decode(invalid));}
        finally{invalid.release();}
    }
}

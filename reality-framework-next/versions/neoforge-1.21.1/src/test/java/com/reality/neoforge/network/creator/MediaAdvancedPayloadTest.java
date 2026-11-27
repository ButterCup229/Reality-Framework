package com.reality.neoforge.network.creator;

import com.reality.core.creator.media.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MediaAdvancedPayloadTest {
    @Test void largeImpulseSurvivesSingleAndFullAtomicBatch(){
        byte[] bytes=new byte[65536];new Random(21).nextBytes(bytes);
        var effect=new AudioEffectChain.Effect("convolution",Map.of(),new AudioImpulse(22050,Base64.getEncoder().encodeToString(bytes)),Map.of());
        var settings=new AudioEffectSettings(1,0,new AudioEffectChain(3,List.of(effect)));
        String hash="a".repeat(64);
        var action=new CanvasMediaAction("audio","reality:media/"+hash+".rfm",hash,"replace","music",1,false,0,0,100,100,1,"contain",5,null,null,"","restart",0,0,settings,null);
        var single=new MediaPlaybackPayload(UUID.randomUUID(),"test","play",action);
        var batch=new MediaPlaybackBatchPayload(UUID.randomUUID(),"test",Collections.nCopies(32,action));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{
            MediaPlaybackPayload.CODEC.encode(buffer,single);assertTrue(buffer.readableBytes()>80000);assertEquals(single,MediaPlaybackPayload.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());buffer.clear();
            MediaPlaybackBatchPayload.CODEC.encode(buffer,batch);assertTrue(buffer.readableBytes()>2_000_000);assertEquals(batch,MediaPlaybackBatchPayload.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());
        }finally{buffer.release();}
    }
}

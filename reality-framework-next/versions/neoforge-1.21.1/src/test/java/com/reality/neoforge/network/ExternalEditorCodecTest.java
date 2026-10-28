package com.reality.neoforge.network;
import com.reality.neoforge.network.creator.*;
import com.reality.common.creator.editor.EditorTransfer;
import net.minecraft.network.FriendlyByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ExternalEditorCodecTest {
    @Test void operationsAndUnicodeChunksRoundtrip(){
        for(var operation:ExternalEditorRequestPayload.Action.values()){
            var original=new ExternalEditorRequestPayload(UUID.randomUUID(),operation,27,0,1,"中文草稿".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var b=new FriendlyByteBuf(Unpooled.buffer());
            try{ExternalEditorRequestPayload.STREAM_CODEC.encode(b,original);var restored=ExternalEditorRequestPayload.STREAM_CODEC.decode(b);assertEquals(original.id(),restored.id());assertEquals(operation,restored.action());assertEquals(27,restored.revision());assertArrayEquals(original.body(),restored.body());}finally{b.release();}
        }
        var reply=new ExternalEditorReplyPayload(UUID.randomUUID(),true,0,1,new byte[]{0,1,-1});var b=new FriendlyByteBuf(Unpooled.buffer());
        try{ExternalEditorReplyPayload.STREAM_CODEC.encode(b,reply);var decoded=ExternalEditorReplyPayload.STREAM_CODEC.decode(b);assertEquals(reply.id(),decoded.id());assertTrue(decoded.success());assertArrayEquals(reply.body(),decoded.body());}finally{b.release();}
    }
    @Test void oversizedAndInvalidChunksRejectedBeforeUse(){
        assertThrows(IllegalArgumentException.class,()->new ExternalEditorRequestPayload(UUID.randomUUID(),ExternalEditorRequestPayload.Action.SAVE_DRAFT,0,0,1,new byte[EditorTransfer.CHUNK_BYTES+1]));
        var b=new FriendlyByteBuf(Unpooled.buffer());try{b.writeUUID(UUID.randomUUID());b.writeBoolean(true);b.writeVarInt(2);b.writeVarInt(1);b.writeByteArray(new byte[0]);assertThrows(IllegalArgumentException.class,()->ExternalEditorReplyPayload.STREAM_CODEC.decode(b));}finally{b.release();}
    }
}

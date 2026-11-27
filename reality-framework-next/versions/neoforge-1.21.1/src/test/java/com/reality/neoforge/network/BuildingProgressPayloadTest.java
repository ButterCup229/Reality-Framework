package com.reality.neoforge.network;

import com.reality.neoforge.network.creator.BuildingProgressPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class BuildingProgressPayloadTest {
    @Test void fixedWireSizeAndSessionIdentityRoundTrip() {
        var message=new BuildingProgressPayload(UUID.randomUUID(),Long.MAX_VALUE);
        var bytes=new FriendlyByteBuf(Unpooled.buffer());
        try { BuildingProgressPayload.CODEC.encode(bytes,message);assertEquals(24,bytes.readableBytes());
            assertEquals(message,BuildingProgressPayload.CODEC.decode(bytes));assertFalse(bytes.isReadable());
        } finally { bytes.release(); }
    }
}

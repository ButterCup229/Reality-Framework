package com.reality.neoforge.network;

import com.reality.neoforge.network.creator.BuildingRenderBoundary;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildingRenderBoundaryTest {
    private static final ResourceLocation DIMENSION = ResourceLocation.parse("minecraft:overworld");

    @Test void optionalPresentationBoundaryRoundTripsWithoutStateOrPrivateData() {
        for (boolean begin : new boolean[]{true,false}) {
            var message = new BuildingRenderBoundary(DIMENSION,Long.MAX_VALUE,begin);
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                BuildingRenderBoundary.CODEC.encode(buffer,message);
                assertEquals(message,BuildingRenderBoundary.CODEC.decode(buffer));
                assertEquals(0,buffer.readableBytes());
            } finally {buffer.release();}
        }
    }

    @Test void invalidWireVersionsAreRejected() {
        for(long version : new long[]{0,-1,Long.MIN_VALUE}) {
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                buffer.writeResourceLocation(DIMENSION);
                buffer.writeVarLong(version);
                buffer.writeBoolean(true);
                assertThrowsExactly(IllegalArgumentException.class,()->BuildingRenderBoundary.CODEC.decode(buffer));
            } finally {buffer.release();}
        }
    }
}

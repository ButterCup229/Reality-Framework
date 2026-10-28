package com.reality.neoforge.network;

import com.reality.neoforge.network.rules.ClientboundRuleSetVersionPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("Rule Network Payload Codec Tests")
class RuleNetworkPayloadCodecTest {

    @Test
    @DisplayName("RuleSetVersion payload accurately encodes and decodes version and rule count")
    void testRuleSetVersionCodecRoundtrip() {
        ClientboundRuleSetVersionPayload original = new ClientboundRuleSetVersionPayload(42L, 15);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());

        ClientboundRuleSetVersionPayload.STREAM_CODEC.encode(buffer, original);
        ClientboundRuleSetVersionPayload decoded = ClientboundRuleSetVersionPayload.STREAM_CODEC.decode(buffer);

        assertEquals(42L, decoded.version());
        assertEquals(15, decoded.ruleCount());
    }
}
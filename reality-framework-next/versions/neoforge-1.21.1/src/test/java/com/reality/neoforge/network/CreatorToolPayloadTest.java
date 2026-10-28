package com.reality.neoforge.network;

import com.reality.neoforge.network.editor.ServerboundConfigureBlockTargetPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CreatorToolPayloadTest {

    @Test
    void testConfigureBlockTargetPayloadSerialization() {
        BlockPos pos = new BlockPos(100, 64, -200);
        List<ServerboundConfigureBlockTargetPayload.VisualStageData> stages = List.of(
                new ServerboundConfigureBlockTargetPayload.VisualStageData("reality:san", "LESS_THAN_OR_EQUAL", 80.0, "minecraft:mossy_cobblestone", 100),
                new ServerboundConfigureBlockTargetPayload.VisualStageData("reality:fear", "GREATER_THAN_OR_EQUAL", 50.0, "minecraft:crying_obsidian", 200),
                new ServerboundConfigureBlockTargetPayload.VisualStageData("mod:corruption", "GREATER_THAN", 90.0, "minecraft:sculk", 300),
                new ServerboundConfigureBlockTargetPayload.VisualStageData("world@time:night", "EQUAL", 1.0, "minecraft:glowstone", 400),
                new ServerboundConfigureBlockTargetPayload.VisualStageData("player_self@combat:kills", "GREATER_THAN", 1000.0, "minecraft:netherite_block", 500)
        );
        ServerboundConfigureBlockTargetPayload payload = new ServerboundConfigureBlockTargetPayload(
                java.util.UUID.randomUUID(), 5, "minecraft:overworld", "minecraft:chest",
                pos,
                false,
                false,
                "神智清醒之箱",
                true,
                "reality:san",
                "LESS_THAN",
                50.0,
                "狂乱深渊之箱",
                true,
                stages
        );

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundConfigureBlockTargetPayload.STREAM_CODEC.encode(buf, payload);

        ServerboundConfigureBlockTargetPayload decoded = ServerboundConfigureBlockTargetPayload.STREAM_CODEC.decode(buf);

        assertEquals(pos, decoded.pos());
        assertFalse(decoded.unbindContainer());
        assertFalse(decoded.bindContainer());
        assertEquals(payload.requestId(),decoded.requestId());
        assertEquals(5,decoded.expectedVersion());
        assertEquals(payload.dimension(),decoded.dimension());
        assertEquals("神智清醒之箱", decoded.containerTitle());
        assertTrue(decoded.enableBranch());
        assertEquals("reality:san", decoded.branchVar());
        assertEquals("LESS_THAN", decoded.branchOp());
        assertEquals(50.0, decoded.branchThreshold());
        assertEquals("狂乱深渊之箱", decoded.branchTitle());
        assertTrue(decoded.createVisualRule());
        assertEquals(5, decoded.visualStages().size());

        assertEquals("reality:san", decoded.visualStages().get(0).variable());
        assertEquals("LESS_THAN_OR_EQUAL", decoded.visualStages().get(0).op());
        assertEquals(80.0, decoded.visualStages().get(0).threshold());
        assertEquals("minecraft:mossy_cobblestone", decoded.visualStages().get(0).visualBlock());
        assertEquals(100, decoded.visualStages().get(0).priority());

        assertEquals("reality:fear", decoded.visualStages().get(1).variable());
        assertEquals("GREATER_THAN_OR_EQUAL", decoded.visualStages().get(1).op());
        assertEquals(50.0, decoded.visualStages().get(1).threshold());
        assertEquals("minecraft:crying_obsidian", decoded.visualStages().get(1).visualBlock());
        assertEquals(200, decoded.visualStages().get(1).priority());

        assertEquals("mod:corruption", decoded.visualStages().get(2).variable());
        assertEquals("GREATER_THAN", decoded.visualStages().get(2).op());
        assertEquals(90.0, decoded.visualStages().get(2).threshold());
        assertEquals("minecraft:sculk", decoded.visualStages().get(2).visualBlock());
        assertEquals(300, decoded.visualStages().get(2).priority());

        assertEquals("world@time:night", decoded.visualStages().get(3).variable());
        assertEquals("EQUAL", decoded.visualStages().get(3).op());
        assertEquals(1.0, decoded.visualStages().get(3).threshold());
        assertEquals("minecraft:glowstone", decoded.visualStages().get(3).visualBlock());
        assertEquals(400, decoded.visualStages().get(3).priority());

        assertEquals("player_self@combat:kills", decoded.visualStages().get(4).variable());
        assertEquals(1000.0, decoded.visualStages().get(4).threshold());
        assertEquals(500, decoded.visualStages().get(4).priority());
    }

    @Test
    void testUnbindPayloadSerialization() {
        BlockPos pos = new BlockPos(10, 20, 30);
        ServerboundConfigureBlockTargetPayload payload = new ServerboundConfigureBlockTargetPayload(
                java.util.UUID.randomUUID(), 0, "minecraft:overworld", "minecraft:chest",
                pos,
                true,
                false,
                "",
                false,
                "",
                "",
                0.0,
                "",
                false,
                List.of()
        );

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundConfigureBlockTargetPayload.STREAM_CODEC.encode(buf, payload);

        ServerboundConfigureBlockTargetPayload decoded = ServerboundConfigureBlockTargetPayload.STREAM_CODEC.decode(buf);

        assertEquals(pos, decoded.pos());
        assertTrue(decoded.unbindContainer());
        assertFalse(decoded.bindContainer());
        assertTrue(decoded.visualStages().isEmpty());
    }
}

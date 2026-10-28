package com.reality.neoforge.network;

import com.reality.common.network.model.PlayerVariableSnapshotModel;
import com.reality.common.network.model.PlayerVariableUpdateModel;
import com.reality.core.id.VariableId;
import com.reality.core.metadata.RealityVersions;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Network Payload Codec Tests")
class NetworkPayloadCodecTest {

    @Test
    @DisplayName("Snapshot payload codec accurately encodes and decodes full variable snapshot")
    void testSnapshotPayloadCodecRoundtrip() {
        UUID playerId = UUID.randomUUID();
        Map<VariableId, Double> vars = Map.of(
                VariableId.of("reality", "san"), 45.0,
                VariableId.of("reality", "fear"), 3.25,
                VariableId.of("reality", "corruption"), 12.0
        );

        PlayerVariableSnapshotModel originalModel = PlayerVariableSnapshotModel.of(playerId, vars);
        ClientboundPlayerVariableSnapshotPayload originalPayload = new ClientboundPlayerVariableSnapshotPayload(originalModel);

        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundPlayerVariableSnapshotPayload.STREAM_CODEC.encode(buffer, originalPayload);

        ClientboundPlayerVariableSnapshotPayload decodedPayload =
                ClientboundPlayerVariableSnapshotPayload.STREAM_CODEC.decode(buffer);

        PlayerVariableSnapshotModel decodedModel = decodedPayload.model();
        assertEquals(RealityVersions.PROTOCOL_VERSION, decodedModel.protocolVersion());
        assertEquals(playerId, decodedModel.playerId());
        assertEquals(3, decodedModel.variables().size());
        assertEquals(45.0, decodedModel.variables().get(VariableId.of("reality", "san")));
        assertEquals(3.25, decodedModel.variables().get(VariableId.of("reality", "fear")));
        assertEquals(12.0, decodedModel.variables().get(VariableId.of("reality", "corruption")));
    }

    @Test
    @DisplayName("Update payload codec accurately encodes and decodes single variable update")
    void testUpdatePayloadCodecRoundtrip() {
        UUID playerId = UUID.randomUUID();
        VariableId varId = VariableId.of("reality", "san");

        PlayerVariableUpdateModel originalModel = PlayerVariableUpdateModel.of(playerId, varId, 78.0);
        ClientboundPlayerVariableUpdatePayload originalPayload = new ClientboundPlayerVariableUpdatePayload(originalModel);

        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundPlayerVariableUpdatePayload.STREAM_CODEC.encode(buffer, originalPayload);

        ClientboundPlayerVariableUpdatePayload decodedPayload =
                ClientboundPlayerVariableUpdatePayload.STREAM_CODEC.decode(buffer);

        PlayerVariableUpdateModel decodedModel = decodedPayload.model();
        assertEquals(RealityVersions.PROTOCOL_VERSION, decodedModel.protocolVersion());
        assertEquals(playerId, decodedModel.playerId());
        assertEquals(varId, decodedModel.variableId());
        assertEquals(78.0, decodedModel.value());
    }

    @Test
    @DisplayName("Payload models reject NaN and Infinity values to prevent protocol pollution")
    void testPayloadRejectsNonFiniteValues() {
        UUID playerId = UUID.randomUUID();
        VariableId varId = VariableId.of("reality", "san");

        assertThrows(IllegalArgumentException.class, () ->
                PlayerVariableUpdateModel.of(playerId, varId, Double.NaN)
        );
        assertThrows(IllegalArgumentException.class, () ->
                PlayerVariableUpdateModel.of(playerId, varId, Double.POSITIVE_INFINITY)
        );

        assertThrows(IllegalArgumentException.class, () ->
                PlayerVariableSnapshotModel.of(playerId, Map.of(varId, Double.NaN))
        );
        assertThrows(IllegalArgumentException.class, () ->
                PlayerVariableUpdateModel.of(playerId, VariableId.of("reality", "x".repeat(128)), 1.0)
        );
    }

    @Test
    @DisplayName("Snapshot codec rejects invalid entry counts and duplicate variable IDs")
    void testSnapshotCodecRejectsMalformedStructure() {
        UUID playerId = UUID.randomUUID();

        FriendlyByteBuf tooLarge = new FriendlyByteBuf(Unpooled.buffer());
        tooLarge.writeVarInt(RealityVersions.PROTOCOL_VERSION);
        tooLarge.writeUUID(playerId);
        tooLarge.writeVarInt(PlayerVariableSnapshotModel.MAX_VARIABLES_PER_SNAPSHOT + 1);
        assertThrows(IllegalArgumentException.class, () ->
                ClientboundPlayerVariableSnapshotPayload.STREAM_CODEC.decode(tooLarge)
        );

        FriendlyByteBuf duplicate = new FriendlyByteBuf(Unpooled.buffer());
        duplicate.writeVarInt(RealityVersions.PROTOCOL_VERSION);
        duplicate.writeUUID(playerId);
        duplicate.writeVarInt(2);
        duplicate.writeUtf("reality:san");
        duplicate.writeDouble(20.0);
        duplicate.writeUtf("reality:san");
        duplicate.writeDouble(30.0);
        assertThrows(IllegalArgumentException.class, () ->
                ClientboundPlayerVariableSnapshotPayload.STREAM_CODEC.decode(duplicate)
        );
    }
    @Test void explicitRemovalRoundTripsWithoutNaN(){
        var model=PlayerVariableUpdateModel.removal(UUID.randomUUID(),VariableId.of("test","zero"));
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{ClientboundPlayerVariableUpdatePayload.STREAM_CODEC.encode(buffer,new ClientboundPlayerVariableUpdatePayload(model));var decoded=ClientboundPlayerVariableUpdatePayload.STREAM_CODEC.decode(buffer).model();assertEquals(model,decoded);assertTrue(decoded.removed());assertTrue(Double.isFinite(decoded.value()));assertEquals(0,buffer.readableBytes());}finally{buffer.release();}
    }
}

package com.reality.neoforge.network;

import com.reality.core.id.VariableId;
import com.reality.core.metadata.RealityVersions;
import com.reality.core.variable.DefaultVariables;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableType;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Editor Network Payload Codec Tests")
class EditorNetworkPayloadCodecTest {
    @Test void hiddenAndVisibleDefinitionsRoundtripBothDirectionsWithoutDroppingDefinitions() {
        var definitions = List.of(DefaultVariables.SAN.withPlayerVisible(false), DefaultVariables.FEAR);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ClientboundSyncVariableDefinitionsPayload.STREAM_CODEC.encode(buffer, ClientboundSyncVariableDefinitionsPayload.of(definitions));
            assertEquals(definitions, ClientboundSyncVariableDefinitionsPayload.STREAM_CODEC.decode(buffer).definitions());
            assertEquals(0, buffer.readableBytes());
            for (var definition : definitions) {
                buffer.clear();
                ServerboundSaveVariableDefinitionPayload.STREAM_CODEC.encode(buffer, ServerboundSaveVariableDefinitionPayload.of(definition));
                assertEquals(definition, ServerboundSaveVariableDefinitionPayload.STREAM_CODEC.decode(buffer).definition());
                assertEquals(0, buffer.readableBytes());
            }
        } finally { buffer.release(); }
    }

    @Test
    @DisplayName("Save definition payload roundtrips successfully via stream codec")
    void testSaveDefinitionPayloadCodecRoundtrip() {
        VariableDefinition def = new VariableDefinition(
                VariableId.of("custom", "mana"),
                "Mana",
                VariableType.FLOAT,
                0.0,
                200.0,
                100.0,
                "Arcane magic points"
        );
        ServerboundSaveVariableDefinitionPayload payload = ServerboundSaveVariableDefinitionPayload.of(def);

        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundSaveVariableDefinitionPayload.STREAM_CODEC.encode(buffer, payload);

        ServerboundSaveVariableDefinitionPayload decoded =
                ServerboundSaveVariableDefinitionPayload.STREAM_CODEC.decode(buffer);

        assertEquals(RealityVersions.PROTOCOL_VERSION, decoded.protocolVersion());
        assertEquals(def.id(), decoded.definition().id());
        assertEquals(def.displayName(), decoded.definition().displayName());
        assertEquals(def.type(), decoded.definition().type());
        assertEquals(def.min(), decoded.definition().min());
        assertEquals(def.max(), decoded.definition().max());
        assertEquals(def.defaultValue(), decoded.definition().defaultValue());
        assertEquals(def.description(), decoded.definition().description());
    }

    @Test
    @DisplayName("Save definition payload codec rejects unsupported protocol version")
    void testSaveDefinitionPayloadRejectsWrongProtocolVersion() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        buffer.writeVarInt(RealityVersions.PROTOCOL_VERSION + 999);
        buffer.writeUtf("custom:mana");
        buffer.writeUtf("Mana");
        buffer.writeEnum(VariableType.FLOAT);
        buffer.writeDouble(0.0);
        buffer.writeDouble(100.0);
        buffer.writeDouble(50.0);
        buffer.writeUtf("description");

        assertThrows(IllegalArgumentException.class, () ->
                ServerboundSaveVariableDefinitionPayload.STREAM_CODEC.decode(buffer)
        );
    }

    @Test
    @DisplayName("Set player variable payload roundtrips successfully via stream codec")
    void testSetPlayerVariablePayloadCodecRoundtrip() {
        UUID targetId = UUID.randomUUID();
        VariableId varId = VariableId.of("reality", "san");
        double value = 85.5;

        ServerboundSetPlayerVariablePayload payload = ServerboundSetPlayerVariablePayload.of(targetId, varId, value);

        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundSetPlayerVariablePayload.STREAM_CODEC.encode(buffer, payload);

        ServerboundSetPlayerVariablePayload decoded =
                ServerboundSetPlayerVariablePayload.STREAM_CODEC.decode(buffer);

        assertEquals(RealityVersions.PROTOCOL_VERSION, decoded.protocolVersion());
        assertEquals(targetId, decoded.targetPlayerId());
        assertEquals(varId, decoded.variableId());
        assertEquals(value, decoded.value());
    }

    @Test
    @DisplayName("Set player variable payload rejects non-finite values and wrong protocol version")
    void testSetPlayerVariablePayloadRejectsMalformed() {
        UUID targetId = UUID.randomUUID();
        VariableId varId = VariableId.of("reality", "san");

        assertThrows(IllegalArgumentException.class, () ->
                ServerboundSetPlayerVariablePayload.of(targetId, varId, Double.NaN)
        );
        assertThrows(IllegalArgumentException.class, () ->
                ServerboundSetPlayerVariablePayload.of(targetId, varId, Double.POSITIVE_INFINITY)
        );

        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        buffer.writeVarInt(RealityVersions.PROTOCOL_VERSION + 1);
        buffer.writeUUID(targetId);
        buffer.writeUtf("reality:san");
        buffer.writeDouble(42.0);

        assertThrows(IllegalArgumentException.class, () ->
                ServerboundSetPlayerVariablePayload.STREAM_CODEC.decode(buffer)
        );
    }

    @Test
    @DisplayName("Sync variable definitions payload roundtrips list of definitions")
    void testSyncVariableDefinitionsPayloadCodecRoundtrip() {
        List<VariableDefinition> defs = List.of(
                DefaultVariables.SAN,
                DefaultVariables.FEAR,
                DefaultVariables.CORRUPTION
        );

        ClientboundSyncVariableDefinitionsPayload payload = ClientboundSyncVariableDefinitionsPayload.of(defs);

        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundSyncVariableDefinitionsPayload.STREAM_CODEC.encode(buffer, payload);

        ClientboundSyncVariableDefinitionsPayload decoded =
                ClientboundSyncVariableDefinitionsPayload.STREAM_CODEC.decode(buffer);

        assertEquals(RealityVersions.PROTOCOL_VERSION, decoded.protocolVersion());
        assertEquals(defs.size(), decoded.definitions().size());
        assertEquals(DefaultVariables.SAN.id(), decoded.definitions().get(0).id());
        assertEquals(DefaultVariables.FEAR.id(), decoded.definitions().get(1).id());
        assertEquals(DefaultVariables.CORRUPTION.id(), decoded.definitions().get(2).id());
    }

    @Test
    @DisplayName("Sync definitions codec rejects counts > 1024, duplicate IDs, and non-finite bounds")
    void testSyncDefinitionsCodecRejectsMalformedData() {
        FriendlyByteBuf tooLarge = new FriendlyByteBuf(Unpooled.buffer());
        tooLarge.writeVarInt(RealityVersions.PROTOCOL_VERSION);
        tooLarge.writeVarInt(ClientboundSyncVariableDefinitionsPayload.MAX_DEFINITIONS + 1);
        assertThrows(IllegalArgumentException.class, () ->
                ClientboundSyncVariableDefinitionsPayload.STREAM_CODEC.decode(tooLarge)
        );

        FriendlyByteBuf duplicate = new FriendlyByteBuf(Unpooled.buffer());
        duplicate.writeVarInt(RealityVersions.PROTOCOL_VERSION);
        duplicate.writeVarInt(2);
        // def 1
        duplicate.writeUtf("reality:san");
        duplicate.writeUtf("Sanity");
        duplicate.writeEnum(VariableType.FLOAT);
        duplicate.writeDouble(0.0);
        duplicate.writeDouble(100.0);
        duplicate.writeDouble(100.0);
        duplicate.writeUtf("desc");
        duplicate.writeEnum(com.reality.core.variable.VariableDomain.LEGACY);
        duplicate.writeBoolean(true); duplicate.writeBoolean(true); duplicate.writeBoolean(true);
        // def 2 duplicate ID
        duplicate.writeUtf("reality:san");
        duplicate.writeUtf("Sanity Dup");
        duplicate.writeEnum(VariableType.FLOAT);
        duplicate.writeDouble(0.0);
        duplicate.writeDouble(100.0);
        duplicate.writeDouble(100.0);
        duplicate.writeUtf("desc");
        duplicate.writeEnum(com.reality.core.variable.VariableDomain.LEGACY);
        duplicate.writeBoolean(true); duplicate.writeBoolean(true); duplicate.writeBoolean(true);
        assertThrows(IllegalArgumentException.class, () ->
                ClientboundSyncVariableDefinitionsPayload.STREAM_CODEC.decode(duplicate)
        );

        FriendlyByteBuf nonFinite = new FriendlyByteBuf(Unpooled.buffer());
        nonFinite.writeVarInt(RealityVersions.PROTOCOL_VERSION);
        nonFinite.writeVarInt(1);
        nonFinite.writeUtf("reality:test");
        nonFinite.writeUtf("Test");
        nonFinite.writeEnum(VariableType.FLOAT);
        nonFinite.writeDouble(Double.NaN);
        nonFinite.writeDouble(100.0);
        nonFinite.writeDouble(0.0);
        nonFinite.writeUtf("desc");
        nonFinite.writeEnum(com.reality.core.variable.VariableDomain.LEGACY);
        nonFinite.writeBoolean(true); nonFinite.writeBoolean(true); nonFinite.writeBoolean(true);
        assertThrows(IllegalArgumentException.class, () ->
                ClientboundSyncVariableDefinitionsPayload.STREAM_CODEC.decode(nonFinite)
        );
    }

    @Test
    @DisplayName("Creator capability and selected-player value codecs roundtrip with finite values only")
    void testCreatorEditorSupportPayloadsRoundtrip() {
        UUID targetId = UUID.randomUUID();
        VariableId variableId = VariableId.of("custom", "mana");

        FriendlyByteBuf permissionBuffer = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundCreatorPermissionPayload.STREAM_CODEC.encode(permissionBuffer,
                new ClientboundCreatorPermissionPayload(true));
        assertTrue(ClientboundCreatorPermissionPayload.STREAM_CODEC.decode(permissionBuffer).creator());

        FriendlyByteBuf requestBuffer = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundRequestPlayerVariableValuePayload.STREAM_CODEC.encode(requestBuffer,
                new ServerboundRequestPlayerVariableValuePayload(targetId, variableId));
        ServerboundRequestPlayerVariableValuePayload request =
                ServerboundRequestPlayerVariableValuePayload.STREAM_CODEC.decode(requestBuffer);
        assertEquals(targetId, request.targetPlayerId());
        assertEquals(variableId, request.variableId());

        FriendlyByteBuf responseBuffer = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundEditorPlayerVariableValuePayload.STREAM_CODEC.encode(responseBuffer,
                new ClientboundEditorPlayerVariableValuePayload(targetId, variableId, 75.0));
        assertEquals(75.0, ClientboundEditorPlayerVariableValuePayload.STREAM_CODEC.decode(responseBuffer).value());

        FriendlyByteBuf invalidResponse = new FriendlyByteBuf(Unpooled.buffer());
        invalidResponse.writeUUID(targetId);
        invalidResponse.writeUtf(variableId.toString());
        invalidResponse.writeDouble(Double.NaN);
        assertThrows(IllegalArgumentException.class, () ->
                ClientboundEditorPlayerVariableValuePayload.STREAM_CODEC.decode(invalidResponse));
    }
}

package com.reality.common.rule.condition;

import com.google.gson.JsonObject;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.condition.Condition;
import com.reality.core.rule.condition.HasVariableCondition;
import com.reality.core.rule.condition.NotHasVariableCondition;
import com.reality.core.rule.condition.PlayerIdentityCondition;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ConditionJsonCodec Tests")
class ConditionJsonCodecTest {

    @Test
    @DisplayName("Comparison condition roundtrip serialization")
    void testComparisonRoundtrip() {
        VariableReference varRef = VariableReference.player(VariableId.parse("reality:san"));
        ComparisonCondition original = new ComparisonCondition(varRef, ComparisonOperator.LESS_THAN_OR_EQUAL, 30.0);

        JsonObject json = ConditionJsonCodec.serialize(original);
        assertEquals("comparison", json.get("type").getAsString());

        Condition decoded = ConditionJsonCodec.deserialize(json);
        assertInstanceOf(ComparisonCondition.class, decoded);
        ComparisonCondition compDecoded = (ComparisonCondition) decoded;
        assertEquals(original.variable().asString(), compDecoded.variable().asString());
        assertEquals(original.operator(), compDecoded.operator());
        assertEquals(original.threshold(), compDecoded.threshold());
    }

    @Test
    @DisplayName("HasVariable and NotHasVariable roundtrip serialization")
    void testHasAndNotHasVariableRoundtrip() {
        VariableReference varRef = VariableReference.player(VariableId.parse("reality:fear"));

        HasVariableCondition hasCond = new HasVariableCondition(varRef);
        JsonObject hasJson = ConditionJsonCodec.serialize(hasCond);
        assertEquals("has_variable", hasJson.get("type").getAsString());

        Condition decodedHas = ConditionJsonCodec.deserialize(hasJson);
        assertInstanceOf(HasVariableCondition.class, decodedHas);
        assertEquals(varRef.asString(), ((HasVariableCondition) decodedHas).variable().asString());

        NotHasVariableCondition notHasCond = new NotHasVariableCondition(varRef);
        JsonObject notHasJson = ConditionJsonCodec.serialize(notHasCond);
        assertEquals("not_has_variable", notHasJson.get("type").getAsString());

        Condition decodedNotHas = ConditionJsonCodec.deserialize(notHasJson);
        assertInstanceOf(NotHasVariableCondition.class, decodedNotHas);
        assertEquals(varRef.asString(), ((NotHasVariableCondition) decodedNotHas).variable().asString());
    }

    @Test
    @DisplayName("PlayerIdentityCondition roundtrip serialization")
    void testPlayerIdentityRoundtrip() {
        UUID targetUuid = UUID.randomUUID();
        PlayerIdentityCondition cond = new PlayerIdentityCondition(targetUuid, true);

        JsonObject json = ConditionJsonCodec.serialize(cond);
        assertEquals("player_identity", json.get("type").getAsString());
        assertEquals(targetUuid.toString(), json.get("player_uuid").getAsString());
        assertTrue(json.get("negated").getAsBoolean());

        Condition decoded = ConditionJsonCodec.deserialize(json);
        assertInstanceOf(PlayerIdentityCondition.class, decoded);
        PlayerIdentityCondition pid = (PlayerIdentityCondition) decoded;
        assertEquals(targetUuid, pid.targetPlayerUuid());
        assertTrue(pid.negated());
    }
}

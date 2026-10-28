package com.reality.core.target;

import com.reality.core.rule.model.TargetKey;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class EntityTargetIdentityTest {

    @Test
    void entityUsesPersistentUuidRatherThanRuntimeId() {
        UUID uuid1 = UUID.randomUUID();
        UUID uuid2 = UUID.randomUUID();

        EntityTargetIdentity entity1 = EntityTargetIdentity.of(uuid1, TargetKey.of("minecraft", "zombie"));
        EntityTargetIdentity entity2 = EntityTargetIdentity.of(uuid2, TargetKey.of("minecraft", "zombie"));

        TargetKey key1 = entity1.toInstanceKey();
        TargetKey key2 = entity2.toInstanceKey();

        assertNotEquals(key1, key2);
        assertEquals("entity:" + uuid1.toString().toLowerCase(), key1.asString());

        EntityTargetIdentity reconstructed = EntityTargetIdentity.fromInstanceKey(key1, TargetKey.of("minecraft", "zombie"));
        assertEquals(uuid1, reconstructed.entityUuid());
    }
}
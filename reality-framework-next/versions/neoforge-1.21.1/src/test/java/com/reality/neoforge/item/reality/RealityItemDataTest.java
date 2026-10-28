package com.reality.neoforge.item.reality;

import com.reality.core.realityitem.RealityItemId;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RealityItemDataTest {

    @Test
    @DisplayName("Round-trips a logical ID without altering unrelated custom data")
    void testLogicalIdRoundTripPreservesCustomData() {
        CompoundTag tag = new CompoundTag();
        tag.putString("carrier_metadata", "preserve-me");
        RealityItemId itemId = RealityItemId.of("reality", "eldritch_flesh");

        RealityItemData.writeLogicalId(tag, itemId);

        assertEquals("preserve-me", tag.getString("carrier_metadata"));
        assertEquals(Optional.of(itemId), RealityItemData.readLogicalId(tag));

        RealityItemData.removeLogicalId(tag);
        assertEquals("preserve-me", tag.getString("carrier_metadata"));
        assertEquals(Optional.empty(), RealityItemData.readLogicalId(tag));
    }

    @Test
    @DisplayName("Handles null and empty defensive cases without throwing")
    void testNullDefensive() {
        assertFalse(RealityItemData.hasRealityItemId(null));
        assertEquals(Optional.empty(), RealityItemData.getRealityItemId(null));
        assertDoesNotThrow(() -> RealityItemData.removeRealityItemId(null));
    }

    @Test
    @DisplayName("Corrupted or malformed NBT safely yields empty without throwing")
    void testMalformedNbtDefense() {
        CompoundTag emptyTag = new CompoundTag();
        assertEquals(Optional.empty(), RealityItemData.readLogicalId(emptyTag));

        CompoundTag partialTag = new CompoundTag();
        partialTag.putString("reality:item_id", "");
        assertEquals(Optional.empty(), RealityItemData.readLogicalId(partialTag));

        CompoundTag invalidFormatTag = new CompoundTag();
        invalidFormatTag.putString("reality:item_id", "invalid characters with spaces and !!");
        assertEquals(Optional.empty(), RealityItemData.readLogicalId(invalidFormatTag));
    }

    @Test
    @DisplayName("NeoForgeRealityItemService initializes default seeds correctly")
    void testServiceRegistryInitialization() {
        NeoForgeRealityItemService service = NeoForgeRealityItemService.getInstance();
        assertNotNull(service.getRegistry());
        assertNotNull(service.getResolver());

        assertTrue(service.getRegistry().has(RealityItemId.of("reality", "eldritch_flesh")));
        assertTrue(service.getRegistry().has(RealityItemId.of("reality", "inert_relic")));
        assertTrue(service.getRegistry().has(RealityItemId.of("reality", "whispering_tome")));
    }
}

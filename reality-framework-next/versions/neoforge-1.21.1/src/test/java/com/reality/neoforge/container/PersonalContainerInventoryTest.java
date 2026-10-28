package com.reality.neoforge.container;

import com.reality.core.container.ContainerId;
import com.reality.core.container.ContainerItem;
import com.reality.core.container.PersonalContainerDefinition;
import com.reality.core.container.PersonalInventoryState;
import com.reality.core.realityitem.RealityItemId;
import com.reality.neoforge.item.reality.RealityItemData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PersonalContainer Platform Component Tests")
class PersonalContainerInventoryTest {

    @Test
    @DisplayName("NBT custom data round-trip preserves RealityItemId for container serialization")
    void testCustomDataTagPreservation() throws Exception {
        CompoundTag tag = new CompoundTag();
        RealityItemId logicalId = RealityItemId.of("reality", "inert_relic");
        RealityItemData.writeLogicalId(tag, logicalId);
        tag.putString("extra_meta", "custom_value");

        String serialized = tag.toString();
        ContainerItem item = ContainerItem.of(3, "minecraft:apple", 1, serialized);

        assertTrue(item.getCustomData().isPresent());
        CompoundTag parsed = TagParser.parseTag(item.getCustomData().get());

        assertEquals(Optional.of(logicalId), RealityItemData.readLogicalId(parsed));
        assertEquals("custom_value", parsed.getString("extra_meta"));
    }

    @Test
    @DisplayName("PersonalContainerDefinition and location key mapping")
    void testContainerDefinitionMapping() {
        ContainerId id = ContainerId.of("reality", "dungeon_vault");
        BlockPos pos = new BlockPos(120, 64, -300);
        NeoForgePersonalContainerService service = NeoForgePersonalContainerService.getInstance();

        assertNotNull(service.getRegistry());
        PersonalContainerDefinition def = PersonalContainerDefinition.builder(id)
                .title("Dungeon Vault")
                .slotCount(27)
                .location(com.reality.core.container.ContainerLocation.of("minecraft:overworld", pos.getX(), pos.getY(), pos.getZ()))
                .build();

        service.getRegistry().register(def);

        Optional<PersonalContainerDefinition> found = service.getRegistry().findByLocation("minecraft:overworld", 120, 64, -300);
        assertTrue(found.isPresent());
        assertEquals(id, found.get().id());
        assertEquals("Dungeon Vault", found.get().title());

        service.getRegistry().unregister(id);
        assertTrue(service.getRegistry().findByLocation("minecraft:overworld", 120, 64, -300).isEmpty());
    }

    @Test
    @DisplayName("PersonalInventoryState isolation verification")
    void testStateIsolation() {
        ContainerId id = ContainerId.of("reality", "chest_test");
        UUID player1 = UUID.randomUUID();
        UUID player2 = UUID.randomUUID();

        PersonalInventoryState state1 = new PersonalInventoryState(id, player1, 27);
        PersonalInventoryState state2 = new PersonalInventoryState(id, player2, 27);

        state1.setItem(0, ContainerItem.of(0, "minecraft:bread", 1));
        state2.setItem(0, ContainerItem.of(0, "minecraft:diamond", 1));

        assertEquals("minecraft:bread", state1.getItem(0).get().itemId());
        assertEquals("minecraft:diamond", state2.getItem(0).get().itemId());
    }
}

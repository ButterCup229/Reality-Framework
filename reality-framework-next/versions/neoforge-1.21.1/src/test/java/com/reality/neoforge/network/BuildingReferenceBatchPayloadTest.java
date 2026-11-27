package com.reality.neoforge.network;

import com.reality.neoforge.network.creator.BuildingReferenceBatchPayload;
import com.reality.neoforge.network.creator.BuildingReferenceBatchPayload.Entry;
import io.netty.buffer.Unpooled;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class BuildingReferenceBatchPayloadTest {
    private static final ResourceLocation DIM = ResourceLocation.parse("minecraft:overworld");
    private static final UUID SESSION = UUID.randomUUID();
    private static final String HASH_A = "a".repeat(64), HASH_B = "b".repeat(64);
    private static final String OWNER = "船".repeat(45);

    private static BuildingReferenceBatchPayload packet(List<Entry> entries) {
        return new BuildingReferenceBatchPayload(SESSION, HASH_A, DIM, OWNER, entries);
    }
    @Test void mixedHashesKeepIndividualSequencesLocationsAndAirFlags() {
        var entries = List.of(new Entry(1, Long.MIN_VALUE, HASH_A, true), new Entry(7, -52, HASH_B, false),
                new Entry(11, 12, HASH_A, false), new Entry(Long.MAX_VALUE, 0, HASH_B, true));
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var sent = packet(entries);
            BuildingReferenceBatchPayload.CODEC.encode(buffer, sent);
            int bytes = buffer.readableBytes(), charge = 0;
            var hashes = new HashSet<String>();
            for (int i = 0; i < entries.size(); i++)
                charge += BuildingReferenceBatchPayload.budgetBytes(i == 0, hashes.add(entries.get(i).hash()), DIM, OWNER);
            assertTrue(charge >= bytes);
            assertEquals(sent, BuildingReferenceBatchPayload.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }

    @Test void rejectsMissingHashesAndNonIncreasingSequences() {
        var one = new Entry(1, 0, HASH_A, false);
        assertThrowsExactly(IllegalArgumentException.class, () -> packet(List.of(one, one)));
        assertThrowsExactly(IllegalArgumentException.class, () -> packet(List.of()));
        assertThrowsExactly(IllegalArgumentException.class, () -> packet(Collections.nCopies(65, one)));
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeUUID(SESSION); buffer.writeUtf(HASH_A); buffer.writeResourceLocation(DIM); buffer.writeUtf(OWNER);
            buffer.writeVarInt(1); buffer.writeVarLong(1); buffer.writeLong(0); buffer.writeByte(2);
            assertThrowsExactly(IllegalArgumentException.class, () -> BuildingReferenceBatchPayload.CODEC.decode(buffer));
        } finally { buffer.release(); }
    }
}

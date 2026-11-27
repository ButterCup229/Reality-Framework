package com.reality.neoforge.creator.building;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Server-thread leases for explicit external edits. Vanilla loads the column
 * asynchronously between ticks. A lease covers only the current prepared column. */
final class BuildingEditChunks implements AutoCloseable {
    private static final TicketType<UUID> TICKET = TicketType.create(
            "reality_building_edit", Comparator.<UUID>naturalOrder());
    private static final int MAX_LOADING = 2;
    private static final int TIMEOUT_TICKS = 600;
    private static final Set<BuildingEditChunks> active = new HashSet<>();

    private final ServerLevel level;
    private final UUID id = UUID.randomUUID();
    private ChunkPos requested;
    private int started;

    BuildingEditChunks(ServerLevel level) {
        this.level = level;
    }

    boolean ready(ChunkPos column) {
        if (requested != null && !requested.equals(column)) {
            throw new IllegalStateException("外部编辑尚未释放上一列区块");
        }
        if (level.getChunkSource().getChunkNow(column.x, column.z) != null) return true;
        if (requested != null) {
            if (level.getServer().getTickCount() - started >= TIMEOUT_TICKS) {
                throw new IllegalStateException("等待目标区块加载超时：" + column.x + ", " + column.z);
            }
            return false;
        }
        if (active.size() >= MAX_LOADING) return false;
        requested = column;
        started = level.getServer().getTickCount();
        active.add(this);
        level.getChunkSource().addRegionTicket(TICKET, column, 0, id);
        return false;
    }

    boolean waiting() {
        return requested != null;
    }

    static int activeCount() {
        return active.size();
    }

    @Override
    public void close() {
        if (requested == null) return;
        level.getChunkSource().removeRegionTicket(TICKET, requested, 0, id);
        requested = null;
        active.remove(this);
    }
}

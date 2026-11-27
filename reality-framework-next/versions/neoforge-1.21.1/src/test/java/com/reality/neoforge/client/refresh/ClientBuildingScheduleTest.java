package com.reality.neoforge.client.refresh;

import com.reality.neoforge.creator.building.BuildingUpdateOrder;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ClientBuildingScheduleTest {
    private final BlockVisualRefreshService service=BlockVisualRefreshService.getInstance();
    private static Object field(Class<?> type,Object target,String name)throws Exception{
        var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(target);
    }
    @SuppressWarnings("unchecked") private static void hint(SectionPos s,int rank)throws Exception{
        ClientBuildingSchedule.updateRank(s.asLong(),rank);
        ((Map<Long,Set<SectionPos>>)field(ClientBuildingSchedule.class,null,"columns"))
                .computeIfAbsent(ChunkPos.asLong(s.x(),s.z()),k->new HashSet<>()).add(s);
        var version=ClientBuildingSchedule.class.getDeclaredField("version");version.setAccessible(true);version.setLong(null,1);
    }
    @AfterEach void clean(){ClientBuildingSchedule.clear();service.clear();}
    @Test void unseenPositionAndExplicitLastRankRemainDistinctWhenNotifyingTheRenderer(){
        clean();
        int last=com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST;
        var s=SectionPos.of(-320,4,875);
        assertEquals(last,ClientBuildingSchedule.rank(s));
        assertTrue(ClientBuildingSchedule.updateRank(s.asLong(),last));
        assertFalse(ClientBuildingSchedule.updateRank(s.asLong(),last));
        assertTrue(ClientBuildingSchedule.updateRank(s.asLong(),-1));
        assertEquals(-1,ClientBuildingSchedule.rank(s));
        assertEquals(last,ClientBuildingSchedule.rank(SectionPos.of(-321,4,875)));
    }
    @Test void lateHighPriorityReachesActualRefreshDispatchBeyondLookAhead()throws Exception{
        clean();for(int i=0;i<5000;i++)service.enqueueSection(SectionPos.of(i,4,0));
        var high=SectionPos.of(-10,4,0);hint(high,0);service.enqueueSection(high);
        var out=new ArrayList<SectionPos>();
        var view=new SectionRefreshOrder.View(8,72,8,null,BuildingUpdateOrder.NEAR_FIRST,ClientBuildingSchedule::rank);
        service.processScheduled(2,2,1000,view,s->true,s->true,s->false,out::add,()->0L);
        assertEquals(List.of(SectionPos.of(0,4,0),high),out,"one FIFO slot plus late high-priority task");
        assertEquals(4999,service.getQueueSize());
    }
    @Test void unloadAndDisconnectClearOnlyIntendedMetadataAndResetQueuedRanks()throws Exception{
        clean();var a=SectionPos.of(-2,4,3);var b=SectionPos.of(-2,5,3);var other=SectionPos.of(2,4,3);
        hint(a,0);hint(b,1);hint(other,2);for(var s:List.of(a,b,other))service.enqueueSection(s);
        ClientBuildingSchedule.unload(-2,3);
        assertEquals(com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST,ClientBuildingSchedule.rank(a));assertEquals(com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST,ClientBuildingSchedule.rank(b));assertEquals(2,ClientBuildingSchedule.rank(other));
        var index=(RefreshPriorityIndex)field(BlockVisualRefreshService.class,service,"scheduling");
        assertEquals(other,index.leading(1).getFirst());
        ClientBuildingSchedule.clear();assertFalse(ClientBuildingSchedule.active());assertEquals(com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST,ClientBuildingSchedule.rank(other));
        assertEquals(3,index.size(),"reset preserves outstanding mesh work, only discards priority hints");
        service.clear();assertEquals(0,index.size());
    }
}

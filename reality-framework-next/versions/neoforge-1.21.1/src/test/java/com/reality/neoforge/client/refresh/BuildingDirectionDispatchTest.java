package com.reality.neoforge.client.refresh;

import com.reality.neoforge.creator.building.BuildingUpdateOrder;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingDirectionDispatchTest {
    private final BlockVisualRefreshService service=BlockVisualRefreshService.getInstance();
    private static Object field(Class<?> type,Object target,String name)throws Exception{
        var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(target);
    }
    @SuppressWarnings("unchecked") private void queue(SectionPos s,int rank)throws Exception{
        ClientBuildingSchedule.updateRank(s.asLong(),rank);
        ((Map<Long,Set<SectionPos>>)field(ClientBuildingSchedule.class,null,"columns"))
                .computeIfAbsent(ChunkPos.asLong(s.x(),s.z()),k->new HashSet<>()).add(s);
        var version=ClientBuildingSchedule.class.getDeclaredField("version");version.setAccessible(true);version.setLong(null,1);
        service.enqueueSection(s);
    }
    private static SectionRefreshOrder.View view(BuildingUpdateOrder order){return new SectionRefreshOrder.View(8,72,8,null,order,ClientBuildingSchedule::rank);}
    @AfterEach void clean(){ClientBuildingSchedule.clear();service.clear();}
    @Test void lateVerticalFrontReachesActualDispatchBeyondTheOldLookAhead()throws Exception{
        for(var order:List.of(BuildingUpdateOrder.TOP_DOWN,BuildingUpdateOrder.BOTTOM_UP)){
            clean();for(int i=0;i<2000;i++)queue(SectionPos.of(i,4,0),2);
            var front=SectionPos.of(20,order==BuildingUpdateOrder.TOP_DOWN?20:-20,0);queue(front,2);
            var out=new ArrayList<SectionPos>();
            service.processScheduled(2,2,1000,view(order),s->true,s->true,s->false,out::add,()->0L);
            assertEquals(List.of(SectionPos.of(0,4,0),front),out);
            assertEquals(1999,service.getQueueSize());
        }
    }
    @Test void nearNeighborhoodIsImmediateAndFarFrontAcceptsLateArrivals()throws Exception{
        for(var order:List.of(BuildingUpdateOrder.NEAR_FIRST,BuildingUpdateOrder.FAR_FIRST)){
            clean();for(int i=100;i<5100;i++)queue(SectionPos.of(i,4,0),1);
            var index=(RefreshPriorityIndex)field(BlockVisualRefreshService.class,service,"scheduling");
            if(order==BuildingUpdateOrder.FAR_FIRST)for(int i=0;i<10;i++)index.leading(128,view(order));
            var front=SectionPos.of(order==BuildingUpdateOrder.NEAR_FIRST?0:10000,4,0);queue(front,1);
            var out=new ArrayList<SectionPos>();
            service.processScheduled(2,2,1000,view(order),s->true,s->true,s->false,out::add,()->0L);
            assertEquals(List.of(SectionPos.of(100,4,0),front),out);
        }
    }
    @Test void movingIntoLateNearbyWorkDoesNotWaitForGlobalDistanceMigration()throws Exception{
        for(int i=1000;i<6000;i++)queue(SectionPos.of(i,4,0),1);
        var index=(RefreshPriorityIndex)field(BlockVisualRefreshService.class,service,"scheduling");
        index.leading(128,view(BuildingUpdateOrder.NEAR_FIRST)); // first index is still migrating
        var front=SectionPos.of(-17,4,0);queue(front,1);
        var moved=new SectionRefreshOrder.View(-20*16+8,72,8,null,BuildingUpdateOrder.NEAR_FIRST,ClientBuildingSchedule::rank);
        var out=new ArrayList<SectionPos>();
        service.processScheduled(2,2,1000,moved,s->true,s->true,s->false,out::add,()->0L);
        assertEquals(List.of(SectionPos.of(1000,4,0),front),out,"48m near work bypasses stale global front in this dispatch");
        assertEquals(4999,service.getQueueSize());
    }
    @Test void nearbyFirstMeshesStillLeaveRoomForReadyRemoteWork()throws Exception{
        var waiting=new HashSet<SectionPos>();
        for(int x=-3;x<=3;x++)for(int y=1;y<=7;y++)for(int z=-3;z<=3;z++){
            var s=SectionPos.of(x,y,z);waiting.add(s);queue(s,0);
        }
        var out=new ArrayList<SectionPos>();service.processReady(400,s->true,s->false,out::add);
        var ready=SectionPos.of(1000,4,0);queue(ready,1);
        for(int i=0;i<40&&!out.contains(ready);i++)service.processScheduled(2,2,1000,
                view(BuildingUpdateOrder.NEAR_FIRST),s->true,s->!waiting.contains(s),s->false,out::add,()->0L);
        assertTrue(out.contains(ready));
        for(var section:waiting)assertEquals(1,Collections.frequency(out,section));
    }
    @Test void unfinishedHeightFrontCannotHideReadyLowerWorkForever()throws Exception{
        clean();var waiting=new HashSet<SectionPos>();
        for(int i=0;i<2000;i++){var s=SectionPos.of(i,20,0);waiting.add(s);queue(s,0);}
        var out=new ArrayList<SectionPos>();
        // Exercise a frontier whose first builds are actually in flight. Merely
        // returning false from compiled does not start a task: fresh high-priority
        // work is entitled to its first dispatch before lower-priority work.
        service.processReady(2000,s->true,s->false,out::add);
        assertEquals(2000,out.size());
        var ready=SectionPos.of(-1,0,0);queue(ready,1);
        for(int tick=0;tick<100&&!out.contains(ready);tick++)
            service.processScheduled(16,16,1000,view(BuildingUpdateOrder.TOP_DOWN),s->true,s->!waiting.contains(s),s->false,out::add,()->0L);
        assertTrue(out.contains(ready),"ready low layer must be discovered through rotating fairness candidates");
        for(var s:waiting)assertTrue(Collections.frequency(out,s)<=1,"do not repeatedly restart a first mesh");
        for(int tick=0;tick<150&&service.getQueueSize()>0;tick++)
            service.processScheduled(16,16,1000,view(BuildingUpdateOrder.TOP_DOWN),s->true,s->true,s->false,out::add,()->0L);
        assertEquals(0,service.getQueueSize(),"every retained final invalidation drains after initial meshes finish");
    }
}

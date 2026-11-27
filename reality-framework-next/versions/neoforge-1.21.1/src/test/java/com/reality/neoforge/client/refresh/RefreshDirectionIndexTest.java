package com.reality.neoforge.client.refresh;

import com.reality.neoforge.creator.building.BuildingUpdateOrder;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RefreshDirectionIndexTest {
    private static SectionRefreshOrder.View view(BuildingUpdateOrder order,double x){
        return new SectionRefreshOrder.View(x,8,8,null,order,s->0);
    }
    @Test void verticalFrontIsGlobalEvenWhenNotificationsArriveInReverseOrder(){
        for(var order:List.of(BuildingUpdateOrder.TOP_DOWN,BuildingUpdateOrder.BOTTOM_UP)){
            var index=new RefreshPriorityIndex();var sections=new ArrayList<SectionPos>();
            for(int y=-32;y<=32;y++)for(int x=0;x<40;x++)sections.add(SectionPos.of(x,y,0));
            Collections.shuffle(sections,new Random(513));sections.forEach(s->index.put(s,3));
            var actual=index.leading(128,view(order,8));
            int expected=order==BuildingUpdateOrder.TOP_DOWN?32:-32;
            assertEquals(expected,actual.getFirst().y());assertEquals(128,actual.size());
            for(int i=1;i<actual.size();i++){
                if(order==BuildingUpdateOrder.TOP_DOWN)assertTrue(actual.get(i).y()<=actual.get(i-1).y());
                else assertTrue(actual.get(i).y()>=actual.get(i-1).y());
            }
            assertEquals(0,index.indexWork().indexed(),"height fronts never rebuild on camera movement");
            var high=SectionPos.of(99,0,0);index.put(high,0);assertEquals(high,index.leading(1,view(order,800)).getFirst());
        }
    }
    @Test void distanceFrontReindexesInBoundedWorkAndFollowsCameraWithoutRestarting(){
        var index=new RefreshPriorityIndex();for(int i=0;i<5000;i++)index.put(SectionPos.of(i,0,0),1);
        for(int tick=0;tick<10;tick++){
            index.leading(128,view(BuildingUpdateOrder.NEAR_FIRST,tick==0?8:80008));
            assertTrue(index.indexWork().indexed()<=RefreshPriorityIndex.REINDEX_PER_TICK);
        }
        assertEquals(0,index.indexWork().remaining(),"moving target must not restart an unfinished migration");
        assertEquals(SectionPos.of(0,0,0),index.leading(1,view(BuildingUpdateOrder.NEAR_FIRST,8)).getFirst());
        for(int tick=0;tick<20;tick++)index.leading(128,view(BuildingUpdateOrder.NEAR_FIRST,80008));
        assertEquals(SectionPos.of(4999,0,0),index.leading(1,view(BuildingUpdateOrder.NEAR_FIRST,80008)).getFirst());
        assertEquals(SectionPos.of(0,0,0),index.leading(1,view(BuildingUpdateOrder.FAR_FIRST,80008)).getFirst());
        assertEquals(5000,index.size());
    }
    @Test void completedDistanceFrontPreservesLayerPriorityAndRotatesWithinBands(){
        var index=new RefreshPriorityIndex();var near=SectionPos.of(0,0,0);var far=SectionPos.of(100,0,0);
        index.put(near,2);index.put(far,0);
        assertEquals(far,index.leading(2,view(BuildingUpdateOrder.NEAR_FIRST,8)).getFirst());
        index.put(near,0);
        assertEquals(near,index.leading(2,view(BuildingUpdateOrder.NEAR_FIRST,8)).getFirst());
        assertEquals(far,index.leading(2,view(BuildingUpdateOrder.FAR_FIRST,8)).getFirst());
        var peers=List.of(SectionPos.of(1,0,0),SectionPos.of(0,1,0),SectionPos.of(0,0,1));
        peers.forEach(s->index.put(s,-1));var initial=index.leading(1,view(BuildingUpdateOrder.NEAR_FIRST,8));
        index.rotate(initial);assertNotEquals(initial,index.leading(1,view(BuildingUpdateOrder.NEAR_FIRST,8)));
        assertEquals(peers.size()+2,new HashSet<>(index.leading(20,view(BuildingUpdateOrder.FAR_FIRST,8))).size());
    }
    @Test void removalsRankChangesAndArrivalsDuringMigrationLoseNoLiveEntries(){
        var index=new RefreshPriorityIndex();var expected=new HashMap<SectionPos,Integer>();
        for(int i=0;i<4000;i++){var s=SectionPos.of(i,0,0);index.put(s,2);expected.put(s,2);}
        index.leading(4,view(BuildingUpdateOrder.NEAR_FIRST,8));
        for(int i=0;i<2500;i++){
            var s=SectionPos.of(i,0,0);
            if(i%3==0){index.remove(s);expected.remove(s);}else{index.put(s,0);expected.put(s,0);}
        }
        for(int i=5000;i<5100;i++){var s=SectionPos.of(i,0,0);index.put(s,1);expected.put(s,1);}
        for(int tick=0;tick<12;tick++)index.leading(128,view(BuildingUpdateOrder.NEAR_FIRST,8));
        for(var order:BuildingUpdateOrder.values()){
            var rows=index.leading(6000,view(order,8));assertEquals(expected.keySet(),new HashSet<>(rows));assertEquals(expected.size(),rows.size());
            for(int i=1;i<rows.size();i++)assertTrue(expected.get(rows.get(i-1))<=expected.get(rows.get(i)));
        }
        for(var s:new ArrayList<>(expected.keySet()))index.remove(s);
        assertEquals(0,index.size());assertTrue(index.leading(100,view(BuildingUpdateOrder.FAR_FIRST,8)).isEmpty());
        index.clear();index.put(SectionPos.of(-9,0,0),4);
        assertEquals(List.of(SectionPos.of(-9,0,0)),index.leading(128,view(BuildingUpdateOrder.NEAR_FIRST,-136)));
    }
}

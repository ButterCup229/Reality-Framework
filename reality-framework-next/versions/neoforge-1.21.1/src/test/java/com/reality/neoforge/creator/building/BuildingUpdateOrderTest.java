package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingUpdateOrderTest {
    private final SectionPos near=SectionPos.of(-2,4,-1),high=SectionPos.of(-2,9,-1),far=SectionPos.of(20,2,-1);
    private final BlockPos eye=new BlockPos(-24,72,-8);
    @Test void allFourOrdersUseSectionsAndDoNotMutateSharedMasks(){
        var expected=List.of(List.of(near,high,far),List.of(far,high,near),List.of(high,near,far),List.of(far,near,high));
        int i=0;
        for(var order:BuildingUpdateOrder.values()){
            var queue=new BuildingPendingSet();for(var section:List.of(far,near,high))queue.addSection(section);
            var copy=new BuildingPendingSet();copy.addAll(queue);
            queue.prioritize(eye,order,s->0);
            assertEquals(expected.get(i++),queue.leadingSections(10),order.name());
            assertEquals(far,copy.firstSection());assertEquals(12288,queue.size());
            queue.pollFirst();assertEquals(12288,copy.size());
        }
    }
    @Test void layerAndExplicitEditPrioritiesPrecedeSpatialOrder(){
        for(var order:BuildingUpdateOrder.values()){
            var queue=new BuildingPendingSet();for(var s:List.of(near,high,far))queue.addSection(s);
            queue.prioritize(eye,order,s->s.equals(far)?0:1);assertEquals(far,queue.firstSection());
            var edit=new BuildingPendingSet();edit.add(high.origin());queue.prioritizeChanges(edit,eye);
            queue.prioritize(eye,order,s->s.equals(far)?0:1);
            assertEquals(high,queue.firstSection());assertEquals(-1,queue.rank(high));
            queue.removeSection(high);queue.addSection(high);assertEquals(com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST,queue.rank(high));
            queue.removeChunk(far.x(),far.z());queue.addSection(far);assertEquals(com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST,queue.rank(far));
            queue.clear();assertEquals(com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST,queue.rank(near));
        }
    }
    @Test void nativeRestorationKeepsDepartingPriorityButNewOwnerOverridesIt(){
        var queue=new BuildingPendingSet();queue.addSection(near);queue.addSection(far);
        queue.inheritRanks(s->s.equals(far)?0:1);
        queue.prioritize(eye,BuildingUpdateOrder.NEAR_FIRST,s->com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST);
        assertEquals(far,queue.firstSection());
        queue.prioritize(eye,BuildingUpdateOrder.NEAR_FIRST,s->s.equals(near)?0:1);
        assertEquals(near,queue.firstSection());
        var copy=new BuildingPendingSet();copy.addAll(queue);
        assertEquals(com.reality.neoforge.network.creator.BuildingLayerPriorityPayload.LAST,copy.rank(near),"observer hints are not part of shared coordinate masks");
    }
    @Test void tiesAndExtremeCoordinatesRemainDeterministic(){
        var rows=List.of(SectionPos.of(-1875000,-4,1874999),SectionPos.of(1874999,19,-1875000),near,high,far);
        for(var order:BuildingUpdateOrder.values())for(var a:rows)for(var b:rows){
            assertEquals(-Integer.signum(order.compare(b,a,0,0,0)),Integer.signum(order.compare(a,b,0,0,0)));
            if(a.equals(b))assertEquals(0,order.compare(a,b,0,0,0));
        }
    }
}

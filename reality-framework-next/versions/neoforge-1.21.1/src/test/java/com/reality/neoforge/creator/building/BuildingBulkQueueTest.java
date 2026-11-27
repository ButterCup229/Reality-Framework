package com.reality.neoforge.creator.building;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildingBulkQueueTest {
    @Test void defaultPlacementFollowsTheClientRefreshSetting(){
        assertEquals(com.reality.neoforge.client.refresh.ClientRenderConfig.sections(),
                com.reality.neoforge.client.buildingcache.ClientBuildingCache.applySectionsPerTick());
    }
    @Test void preparingSectionsRetainPriorityWhileReadyDisconnectedSectionsDrain(){
        var source=new BuildingPendingSet();
        for(int i=0;i<1000;i++)source.addSection(SectionPos.of(i*2,4,-i));
        var queue=new BuildingPendingSet();queue.addAll(source);
        var window=queue.leadingSections(32);assertEquals(32,window.size());
        var first=window.getFirst();var ready=window.get(15);
        for(int i=0;i<4096;i++)assertNotNull(queue.pollSection(ready));
        assertNull(queue.pollSection(ready));assertEquals(first,queue.firstSection());
        assertEquals(4096,source.sectionSize(ready));assertEquals(999*4096,queue.size());
        queue.removeChunk(first.x(),first.z());assertFalse(queue.leadingSections(32).contains(first));
        queue.addSection(first);assertEquals(4096,queue.sectionSize(first));
        assertEquals(0,queue.leadingSections(0).size());
    }
}

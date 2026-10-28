package com.reality.neoforge.client.refresh;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class BlockLightScanQueueTest {
    private static final ResourceLocation DIRT=ResourceLocation.parse("minecraft:dirt"),GLASS=ResourceLocation.parse("minecraft:glass");
    @Test void scansExactlyOneSectionUnderBudgetWithoutDuplicateJobs(){
        var q=new BlockLightScanQueue();var s=SectionPos.of(-2,-1,3);q.enqueue(s,Set.of(DIRT));q.enqueue(s,Set.of(GLASS));assertEquals(1,q.size());
        var seen=new HashSet<BlockPos>();for(int i=0;i<16;i++)assertEquals(256,q.drain(256,x->true,(p,types)->{assertEquals(Set.of(DIRT,GLASS),types);assertEquals(s,SectionPos.of(p));assertTrue(seen.add(p.immutable()));}));
        assertEquals(4096,seen.size());assertEquals(0,q.size());assertEquals(0,q.drain(256,x->true,(p,t)->fail()));
    }
    @Test void unloadAndMissingChunkDiscardRatherThanBusyWait(){var q=new BlockLightScanQueue();q.enqueue(SectionPos.of(1,2,3),Set.of(DIRT));q.unload(1,3);assertEquals(0,q.size());q.enqueue(SectionPos.of(2,4,6),Set.of(DIRT));assertEquals(0,q.drain(256,s->false,(p,t)->fail()));assertEquals(0,q.size());}
    @Test void repeatedPacketsDoNotStarveLaterCellsOrSections(){
        var q=new BlockLightScanQueue();var s=SectionPos.of(0,0,0);q.enqueue(s,Set.of());assertEquals(0,q.size());q.enqueue(s,Set.of(DIRT));q.drain(10,x->true,(p,t)->{});q.enqueue(s,Set.of(DIRT));
        var second=SectionPos.of(1,0,0);q.enqueue(second,Set.of(GLASS));q.drain(4086,x->true,(p,t)->assertEquals(s,SectionPos.of(p)));
        q.drain(4096,x->true,(p,t)->assertEquals(second,SectionPos.of(p)));assertEquals(1,q.size());
        q.drain(1,x->true,(p,t)->assertEquals(BlockPos.ZERO,p));q.clear();assertEquals(0,q.size());
    }
}

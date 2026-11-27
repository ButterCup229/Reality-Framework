package com.reality.neoforge.client.render.block;

import com.reality.neoforge.creator.building.BuildingPendingSet;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ClientBuildingRangeOwnershipTest {
    private static volatile long checksum;
    private static BitSet mask(Map<Long,BuildingPendingSet> map,SectionPos section){var cells=map.get(ChunkPos.asLong(section.x(),section.z()));return cells==null?new BitSet():cells.sectionMask(section);}
    @Test void partialProgressMatchesCellUpdatesAtEveryYieldAndPreservesNeighbors(){
        var random=new Random(332198);
        var section=SectionPos.of(-2,3,-4);var neighbor=SectionPos.of(-2,4,-4);
        for(int trial=0;trial<30;trial++){
            var old=new BitSet(4096);var next=new BitSet(4096);for(int i=0;i<4096;i++){if(random.nextBoolean())old.set(i);if(random.nextBoolean())next.set(i);}
            var copy=(BitSet)next.clone();var scalar=new HashMap<Long,BuildingPendingSet>();var batched=new HashMap<Long,BuildingPendingSet>();
            for(var map:List.of(scalar,batched)){ClientBuildingScenes.replaceSectionOwnership(map,section,old);ClientBuildingScenes.replaceSectionOwnership(map,neighbor,old);}
            for(int from=0;from<4096;){int to=Math.min(4096,from+1+random.nextInt(500));
                for(int i=from;i<to;i++)ClientBuildingScenes.updateCellOwnership(scalar,section.relativeToBlockPos((short)i),next.get(i));
                ClientBuildingScenes.replaceRangeOwnership(batched,section,next,from,to);
                assertEquals(mask(scalar,section),mask(batched,section),"unvisited cells must retain old ownership at a tick boundary");
                assertEquals(old,mask(batched,neighbor));from=to;
            }
            assertEquals(copy,next,"cached target mask remains immutable");
            var invalid=new BitSet();invalid.set(4096);
            assertThrows(IllegalArgumentException.class,()->ClientBuildingScenes.replaceRangeOwnership(batched,section,invalid,0,1));
            assertThrows(IllegalArgumentException.class,()->ClientBuildingScenes.replaceRangeOwnership(batched,section,next,2,1));
            assertEquals(next,mask(batched,section));
        }
    }
    @Test void compareActualRangeAndCellPathsWithConsumedResults(){
        var bean=(com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();long thread=Thread.currentThread().threadId();
        var target=new BitSet(4096);target.set(0,4096);var oldTime=new long[7];var newTime=new long[7];var oldBytes=new long[7];var newBytes=new long[7];
        for(int round=-2;round<7;round++){
            var scalar=new HashMap<Long,BuildingPendingSet>();var batch=new HashMap<Long,BuildingPendingSet>();
            long allocated=bean.getThreadAllocatedBytes(thread),start=System.nanoTime();
            for(int s=0;s<128;s++){var section=SectionPos.of(s,4,0);for(int i=0;i<4096;i++)ClientBuildingScenes.updateCellOwnership(scalar,section.relativeToBlockPos((short)i),true);}
            long oldNanos=System.nanoTime()-start,oldAlloc=bean.getThreadAllocatedBytes(thread)-allocated;
            allocated=bean.getThreadAllocatedBytes(thread);start=System.nanoTime();
            for(int s=0;s<128;s++){var section=SectionPos.of(s,4,0);for(int from=0;from<4096;from+=512)ClientBuildingScenes.replaceRangeOwnership(batch,section,target,from,from+512);}
            long nanos=System.nanoTime()-start,alloc=bean.getThreadAllocatedBytes(thread)-allocated;
            for(int s=0;s<128;s++){var section=SectionPos.of(s,4,0);assertEquals(mask(scalar,section),mask(batch,section));checksum+=mask(batch,section).cardinality();}
            if(round>=0){oldTime[round]=oldNanos;newTime[round]=nanos;oldBytes[round]=oldAlloc;newBytes[round]=alloc;}
        }
        System.out.println("RANGE_OWNERSHIP_BENCH oldNanos="+Arrays.toString(oldTime)+" rangeNanos="+Arrays.toString(newTime)+" oldBytes="+Arrays.toString(oldBytes)+" rangeBytes="+Arrays.toString(newBytes)+" checksum="+checksum);
    }
}

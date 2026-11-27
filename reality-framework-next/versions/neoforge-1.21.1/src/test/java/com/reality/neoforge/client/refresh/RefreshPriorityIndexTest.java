package com.reality.neoforge.client.refresh;

import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RefreshPriorityIndexTest {
    @Test void lateHighPriorityBypassesLargeBacklogAndRemovalLeavesNoTail(){
        var index=new RefreshPriorityIndex();for(int i=0;i<5000;i++)index.put(SectionPos.of(i,4,0),10);
        var high=SectionPos.of(-1,4,0);index.put(high,0);
        assertEquals(high,index.leading(128).getFirst());assertEquals(128,index.leading(128).size());
        index.rotate(index.leading(128));assertEquals(high,index.leading(1).getFirst());
        index.put(high,64);assertNotEquals(high,index.leading(128).getFirst());
        for(int i=0;i<5000;i++)index.remove(SectionPos.of(i,4,0));
        assertEquals(List.of(high),index.leading(128));index.remove(high);assertEquals(0,index.size());assertTrue(index.leading(128).isEmpty());
    }
    @Test void rankChangesAndRotationNeverDuplicateOrLoseMembers(){
        var index=new RefreshPriorityIndex();var expected=new HashMap<SectionPos,Integer>();var random=new Random(814);
        for(int n=0;n<5000;n++){
            var s=SectionPos.of(random.nextInt(100),4,0);int rank=random.nextInt(65);
            if(n%4==0){index.remove(s);expected.remove(s);}else{index.put(s,rank);expected.put(s,rank);}
            index.rotate(index.leading(7));var rows=index.leading(200);
            assertEquals(expected.keySet(),new HashSet<>(rows));assertEquals(expected.size(),rows.size());
            for(int i=1;i<rows.size();i++)assertTrue(expected.get(rows.get(i-1))<=expected.get(rows.get(i)));
        }
        index.clear();assertEquals(0,index.size());assertEquals(List.of(),index.leading(2));
    }
}

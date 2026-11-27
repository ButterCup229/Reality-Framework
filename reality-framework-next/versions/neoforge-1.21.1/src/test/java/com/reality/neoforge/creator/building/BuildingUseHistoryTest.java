package com.reality.neoforge.creator.building;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class BuildingUseHistoryTest {
    @Test void backpressureRetainsPendingUsesAndAgesOnlyTheOldestFinishedIdentity(){
        var evicted=new ArrayList<Long>();
        var history=new BuildingUseHistory<String>(3,(id,value)->{
            assertEquals(Long.toString(id),value);
            evicted.add(id);
        });
        for(long i=1;i<=4;i++)history.put(i,Long.toString(i),true);
        history.put(5,"5",false);
        assertEquals(List.of(5L),evicted);
        history.completed(List.of(3L,2L));
        assertEquals(List.of(5L,2L),evicted);
        assertEquals("1",history.get(1));
        assertEquals("4",history.get(4));
        history.remove(3);
        history.completed(List.of(3L,2L));
        history.put(6,"6",false);history.put(7,"7",false);
        assertEquals(List.of(5L,2L,6L),evicted);
    }
    @Test void aLongLivedUnconfirmedSectionSurvivesThousandsOfOtherUses(){
        var history=new BuildingUseHistory<Long>(32,(id,value)->assertEquals(id,value));
        history.put(1,1L,true);
        for(long n=2;n<=16000;n++)history.put(n,n,false);
        assertEquals(1L,history.get(1));
        history.completed(List.of(1L));
        history.put(16001,16001L,false);
        assertNull(history.get(1));
        assertEquals(16001L,history.get(16001));
    }
}

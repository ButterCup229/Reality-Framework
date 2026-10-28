package com.reality.neoforge.client.peek;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PeekCacheAdmissionTest {
    @Test void evictsHiddenInsteadOfVisibleAtBudgetLimit(){
        var costs=new LinkedHashMap<String,Long>();costs.put("visible",60L);costs.put("hidden",40L);
        var plan=PeekCacheAdmission.plan(costs,Set.of("visible","incoming"),"incoming",40,100,10);
        assertTrue(plan.accepted());assertEquals(List.of("hidden"),plan.evictions());assertEquals(2,costs.size());
    }
    @Test void overBudgetVisibleSetStaysStableAcrossRepeatedRequests(){
        var costs=Map.of("a",60L,"b",40L);
        for(int i=0;i<100;i++){
            var plan=PeekCacheAdmission.plan(costs,Set.of("a","b","new"),"new",10,100,10);
            assertFalse(plan.accepted());assertTrue(plan.evictions().isEmpty());
        }
        var afterTurn=PeekCacheAdmission.plan(costs,Set.of("a","new"),"new",10,100,10);
        assertTrue(afterTurn.accepted());assertEquals(List.of("b"),afterTurn.evictions());
    }
    @Test void replacementAndSectionCountUseFinalResidentSize(){
        var costs=Map.of("a",60L,"b",40L);
        assertTrue(PeekCacheAdmission.plan(costs,Set.of("a","b"),"a",60,100,2).accepted());
        assertFalse(PeekCacheAdmission.plan(costs,Set.of("a","b"),"new",0,100,2).accepted());
        assertFalse(PeekCacheAdmission.plan(costs,Set.of("a","b"),"a",61,100,2).accepted());
    }
}
